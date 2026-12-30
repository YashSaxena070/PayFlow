package com.payflow.checkout.service;

import com.payflow.checkout.dto.CheckoutSessionResponse;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.common.web.Urls;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.repository.MerchantRepository;
import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.service.CheckoutTokens;
import com.payflow.payment.service.FailureClassifier;
import com.payflow.payment.service.PaymentInitiator;
import com.payflow.payment.service.PaymentSyncService;
import com.payflow.payment.service.PaymentViews;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.PaymentMethods;
import com.payflow.provider.service.ConnectorService;
import com.payflow.provider.service.GatewayRegistry;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.provider.spi.GatewayDescriptor;
import com.payflow.routing.engine.RoutingDecision;
import com.payflow.routing.engine.RoutingInput;
import com.payflow.routing.service.RoutingService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.payflow.common.web.Urls.withQuery;
import static com.payflow.provider.service.CredentialValues.mask;

/**
 * The customer-facing side of a payment: the hosted payment page reads the session, sends the customer to the
 * gateway, and lets them retry or cancel. Access needs the link's client secret or a signed return token.
 */
@Service
public class CheckoutService {

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final CheckoutTokens tokens;
    private final PaymentSyncService sync;
    private final PaymentInitiator initiator;
    private final RoutingService routing;
    private final ConnectorService connectors;
    private final GatewayRegistry registry;
    private final ProviderCatalog catalog;
    private final PayflowProperties properties;
    private final Clock clock;

    public CheckoutService(PaymentRepository payments, PaymentAttemptRepository attempts, MerchantRepository merchants,
                           CheckoutTokens tokens, PaymentSyncService sync, PaymentInitiator initiator,
                           RoutingService routing, ConnectorService connectors, GatewayRegistry registry,
                           ProviderCatalog catalog, PayflowProperties properties, Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.merchants = merchants;
        this.tokens = tokens;
        this.sync = sync;
        this.initiator = initiator;
        this.routing = routing;
        this.connectors = connectors;
        this.registry = registry;
        this.catalog = catalog;
        this.properties = properties;
        this.clock = clock;
    }

    public CheckoutSessionResponse session(UUID paymentId, String clientSecret, String returnToken) {
        Payment payment = authorize(paymentId, clientSecret, returnToken);
        closeIfExpired(payment);
        return view(paymentId);
    }

    /** Checks with the gateway now (the page polls this while a payment is processing). */
    public CheckoutSessionResponse refresh(UUID paymentId, String clientSecret, String returnToken) {
        Payment payment = authorize(paymentId, clientSecret, returnToken);
        if (payment.getStatus().isOpen()) {
            sync.syncPayment(paymentId);
        }
        closeIfExpired(payments.findById(paymentId).orElseThrow());
        return view(paymentId);
    }

    /** Starts a new attempt, preferring a gateway the customer has not tried yet. */
    public CheckoutSessionResponse retry(UUID paymentId, String clientSecret, String returnToken, String chosenMethod) {
        Payment payment = authorize(paymentId, clientSecret, returnToken);
        Instant now = clock.instant();
        if (payment.getStatus().isOpen() && payment.isExpiredAt(now)) {
            closeIfExpired(payment);
            throw new PayflowException(ErrorCode.CHECKOUT_EXPIRED);
        }
        if (payment.getStatus() != PaymentStatus.CREATED && payment.getStatus() != PaymentStatus.REQUIRES_ACTION) {
            throw new PayflowException(ErrorCode.PAYMENT_NOT_RETRYABLE,
                    "This payment is " + payment.getStatus().name().toLowerCase(Locale.ROOT) + " and cannot be retried");
        }
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        if (customerAttempts(all) >= properties.getRouting().getMaxAttemptsPerPayment()) {
            throw new PayflowException(ErrorCode.MAX_ATTEMPTS_REACHED);
        }
        String method = retryMethod(payment, all, chosenMethod);
        sync.closeForRetry(paymentId);
        RoutingDecision decision = routing.decide(payment.getMerchantId(), retryInput(payment, all, method));
        if (decision.isEmpty()) {
            throw new PayflowException(ErrorCode.NO_ELIGIBLE_CONNECTOR,
                    "No payment option is available for this payment right now. Please try again later.");
        }
        initiator.initiate(paymentId, decision.route(), method);
        return view(paymentId);
    }

    public CheckoutSessionResponse cancel(UUID paymentId, String clientSecret, String returnToken) {
        Payment payment = authorize(paymentId, clientSecret, returnToken);
        if (payment.getStatus() == PaymentStatus.CREATED || payment.getStatus() == PaymentStatus.REQUIRES_ACTION) {
            sync.cancel(paymentId, "The customer cancelled the payment on the checkout page.");
        }
        return view(paymentId);
    }

    /**
     * The customer is back from the gateway. Applies the gateway's signed result (if it sent one) and its current
     * status, then returns where to send the customer: the hosted payment page, which shows the outcome.
     */
    public String handleReturn(UUID paymentId, UUID attemptId, String returnToken, Map<String, String> params) {
        Optional<UUID> tokenAttempt = tokens.verifyReturnToken(paymentId, returnToken);
        if (tokenAttempt.isEmpty() || !tokenAttempt.get().equals(attemptId)) {
            return withQuery(tokens.checkoutPageUrl(paymentId, null), "error=invalid_return");
        }
        Optional<PaymentAttempt> attempt = attempts.findById(attemptId).filter(a -> a.getPaymentId().equals(paymentId));
        if (attempt.isPresent()) {
            sync.applyReturn(paymentId, attemptId, params);
            PaymentAttempt current = attempts.findById(attemptId).orElseThrow();
            if (current.getStatus().isActive()) {
                sync.syncAttempt(paymentId, attemptId, "return");
            }
        }
        return tokens.checkoutPageUrl(paymentId, returnToken);
    }

    // ------------------------------------------------------------------------------------------------------------

    private Payment authorize(UUID paymentId, String clientSecret, String returnToken) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> new PayflowException(ErrorCode.CHECKOUT_TOKEN_INVALID));
        boolean allowed = (clientSecret != null && tokens.verifyClientSecret(payment, clientSecret))
                || (returnToken != null && tokens.verifyReturnToken(paymentId, returnToken).isPresent());
        if (!allowed) {
            throw new PayflowException(ErrorCode.CHECKOUT_TOKEN_INVALID);
        }
        return payment;
    }

    private void closeIfExpired(Payment payment) {
        if ((payment.getStatus() == PaymentStatus.CREATED || payment.getStatus() == PaymentStatus.REQUIRES_ACTION)
                && payment.isExpiredAt(clock.instant())) {
            sync.syncPayment(payment.getId());
            sync.expire(payment.getId());
        }
    }

    private static GatewayCode requestedConnector(Payment payment) {
        if (payment.getRoutingExplanation() == null) {
            return null;
        }
        try {
            String code = Json.read(payment.getRoutingExplanation(), RoutingDecision.Explanation.class).requestedConnector();
            return GatewayCode.find(code).orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static long customerAttempts(List<PaymentAttempt> all) {
        return all.stream().filter(a -> a.getStatus() != AttemptStatus.ERROR && a.getStatus() != AttemptStatus.INITIATING)
                .count();
    }

    /** The fixed method, else the customer's choice, else the method of their last attempt. */
    private static String retryMethod(Payment payment, List<PaymentAttempt> all, String chosenMethod) {
        if (payment.getPaymentMethod() != null) {
            return payment.getPaymentMethod();
        }
        String chosen = PaymentMethods.normalize(chosenMethod);
        if (chosen != null) {
            return chosen;
        }
        return all.stream().max(Comparator.comparingInt(PaymentAttempt::getAttemptNumber))
                .map(PaymentAttempt::getPaymentMethod).orElse(null);
    }

    private RoutingInput retryInput(Payment payment, List<PaymentAttempt> all, String method) {
        return new RoutingInput(payment.getAmountMinor(), payment.getCurrency(), method, payment.customer(),
                payment.metadata(), requestedConnector(payment), triedGateways(all));
    }

    private Set<GatewayCode> triedGateways(List<PaymentAttempt> all) {
        return all.stream().filter(a -> a.getStatus() != AttemptStatus.ERROR)
                .map(a -> catalog.codeOf(a.getProviderId())).collect(Collectors.toSet());
    }

    /**
     * The gateway to move the customer to without asking, or null. Only after a definite decline (never while a
     * result is pending), only for gateway- or bank-side reasons, and only to a gateway not tried yet.
     */
    private String autoSwitchTo(Payment payment, List<PaymentAttempt> all, Optional<PaymentAttempt> latest,
                                boolean canRetry) {
        if (!canRetry || latest.isEmpty()) {
            return null;
        }
        PaymentAttempt last = latest.get();
        boolean declined = last.getStatus() == AttemptStatus.FAILED
                || (last.getStatus() == AttemptStatus.REQUIRES_ACTION && last.getFailureCode() != null);
        if (!declined || !FailureClassifier.worthAnotherGateway(last.getFailureCode(), last.getFailureMessage())) {
            return null;
        }
        RoutingDecision decision;
        try {
            decision = routing.decide(payment.getMerchantId(), retryInput(payment, all, retryMethod(payment, all, null)));
        } catch (RuntimeException e) {
            return null;
        }
        if (decision.isEmpty()) {
            return null;
        }
        GatewayCode next = decision.route().get(0).connector().code();
        if (triedGateways(all).contains(next)) {
            return null;
        }
        return registry.get(next).descriptor().displayName();
    }

    private CheckoutSessionResponse view(UUID paymentId) {
        Payment p = payments.findById(paymentId).orElseThrow();
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        Merchant merchant = merchants.findById(p.getMerchantId()).orElseThrow();
        Optional<PaymentAttempt> latest = all.stream().max(Comparator.comparingInt(PaymentAttempt::getAttemptNumber));
        Instant now = clock.instant();
        int maxAttempts = properties.getRouting().getMaxAttemptsPerPayment();
        int used = (int) customerAttempts(all);
        boolean processing = all.stream().anyMatch(a -> a.getStatus() == AttemptStatus.PROCESSING
                || a.getStatus() == AttemptStatus.INITIATING);
        boolean open = p.getStatus() == PaymentStatus.CREATED || p.getStatus() == PaymentStatus.REQUIRES_ACTION;
        boolean canRetry = open && !p.isExpiredAt(now) && !processing && used < maxAttempts;
        String connector = latest.map(a -> catalog.codeOf(a.getProviderId()).code()).orElse(p.getConnectorCode());
        String connectorName = connector == null ? null
                : GatewayCode.find(connector).map(c -> registry.get(c).descriptor().displayName()).orElse(null);
        CustomerInfo customer = p.customer();
        String returnUrl = p.getReturnUrl() == null ? null : withQuery(p.getReturnUrl(),
                "fluxpay_payment_id=" + p.getId() + "&fluxpay_status=" + p.getStatus().name().toLowerCase(Locale.ROOT)
                        + "&order_id=" + Urls.encode(p.getOrderId()));
        return new CheckoutSessionResponse(p.getId(), p.getStatus().name(), p.getAmountMinor(), p.getCurrency(),
                p.getDescription(), p.getOrderId(),
                new CheckoutSessionResponse.Merchant(merchant.getName(), merchant.getBrandColor(),
                        merchant.getSupportEmail(), merchant.getWebsiteUrl()),
                customer == null ? null : new CheckoutSessionResponse.Customer(customer.name(),
                        maskEmail(customer.email()), customer.phone() == null ? null : mask(customer.phone())),
                p.getPaymentMethod(), availableMethods(p),
                connector, connectorName, p.getMode() == null ? null : p.getMode().name(),
                PaymentViews.currentAction(p, all), latest.map(a -> a.getStatus().name()).orElse(null),
                p.getStatus() == PaymentStatus.SUCCEEDED ? null : p.getFailureMessage(),
                canRetry, open, used, maxAttempts, returnUrl, p.getExpiresAt(), p.getSucceededAt(),
                autoSwitchTo(p, all, latest, canRetry));
    }

    /** Methods the customer can pick when the merchant did not fix one: what the usable connectors offer. */
    private List<String> availableMethods(Payment payment) {
        if (payment.getPaymentMethod() != null) {
            return List.of(payment.getPaymentMethod());
        }
        Set<String> offered = new LinkedHashSet<>();
        for (ResolvedConnector c : connectors.resolveAll(payment.getMerchantId())) {
            GatewayDescriptor d = registry.get(c.code()).descriptor();
            if (c.usable() && d.currencies().contains(payment.getCurrency())) {
                offered.addAll(d.methods());
            }
        }
        return PaymentMethods.ALL.stream().filter(offered::contains).toList();
    }

    private static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 1) {
            return email;
        }
        return email.charAt(0) + "•••" + email.substring(at - 1);
    }
}
