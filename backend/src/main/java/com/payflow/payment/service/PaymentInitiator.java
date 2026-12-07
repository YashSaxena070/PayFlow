package com.payflow.payment.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.repository.MerchantRepository;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ConnectorService;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.provider.spi.AttemptRef;
import com.payflow.provider.spi.CreatePaymentCommand;
import com.payflow.provider.spi.CreateResult;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;
import com.payflow.routing.engine.RoutingDecision.RouteStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Starts a payment at the gateways of a route, in order, until one accepts it. Starting a payment never moves
 * money (the customer still has to act), so any error is safe to fail over from. Gateway calls run outside
 * database transactions; each step's bookkeeping runs in its own short transaction.
 */
@Service
public class PaymentInitiator {

    private static final Logger log = LoggerFactory.getLogger(PaymentInitiator.class);
    /** Upper bound on attempts per payment, gateway errors included. */
    private static final int HARD_ATTEMPT_CAP = 20;

    private final TransactionTemplate tx;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final CheckoutTokens tokens;
    private final ConnectorService connectors;
    private final GatewayInvoker gateways;
    private final OutboxService outbox;
    private final PaymentViews views;
    private final PayflowProperties properties;
    private final Clock clock;

    public PaymentInitiator(PlatformTransactionManager transactionManager, PaymentRepository payments,
                            PaymentAttemptRepository attempts, MerchantRepository merchants, CheckoutTokens tokens,
                            ConnectorService connectors, GatewayInvoker gateways, OutboxService outbox,
                            PaymentViews views, PayflowProperties properties, Clock clock) {
        this.tx = new TransactionTemplate(transactionManager);
        this.payments = payments;
        this.attempts = attempts;
        this.merchants = merchants;
        this.tokens = tokens;
        this.connectors = connectors;
        this.gateways = gateways;
        this.outbox = outbox;
        this.views = views;
        this.properties = properties;
        this.clock = clock;
    }

    private record Prepared(UUID attemptId, CreatePaymentCommand command) {
    }

    /** Returns the attempt that was started, or empty when no gateway on the route could start the payment. */
    public Optional<UUID> initiate(UUID paymentId, List<RouteStep> route) {
        return initiate(paymentId, route, null);
    }

    /**
     * @param method payment method the customer chose on the checkout page, for payments created without one
     */
    public Optional<UUID> initiate(UUID paymentId, List<RouteStep> route, String method) {
        GatewayException lastError = null;
        for (RouteStep step : route) {
            ResolvedConnector connector = step.connector();
            Prepared prepared = tx.execute(status -> prepare(paymentId, connector, method));
            if (prepared == null) {
                break;
            }
            long started = System.nanoTime();
            try {
                CreateResult result = gateways.call(connector.code(),
                        () -> gateways.adapter(connector.code()).createPayment(connector.context(), prepared.command()));
                long latency = elapsedMillis(started);
                Boolean wanted = tx.execute(status -> started(paymentId, prepared.attemptId(), connector, result, latency));
                if (!Boolean.TRUE.equals(wanted)) {
                    cancelQuietly(connector, paymentId, prepared.attemptId(), result.providerReference());
                }
                return Optional.of(prepared.attemptId());
            } catch (GatewayException e) {
                lastError = e;
                log.warn("{} could not start payment {} (attempt {}): {} - {}", connector.code().code(), paymentId,
                        prepared.attemptId(), e.kind(), e.getMessage());
                recordError(paymentId, prepared.attemptId(), e, elapsedMillis(started));
            } catch (RuntimeException e) {
                log.error("Unexpected error from the {} adapter for payment {}", connector.code().code(), paymentId, e);
                lastError = new GatewayException(connector.code(), GatewayErrorKind.UNEXPECTED_RESPONSE,
                        "Unexpected error while starting the payment at " + connector.code().code());
                recordError(paymentId, prepared.attemptId(), lastError, elapsedMillis(started));
            }
        }
        GatewayException finalError = lastError;
        tx.executeWithoutResult(status -> nothingStarted(paymentId, finalError));
        return Optional.empty();
    }

    private Prepared prepare(UUID paymentId, ResolvedConnector connector, String chosenMethod) {
        Payment payment = payments.lockById(paymentId).orElseThrow();
        if (payment.getStatus() != PaymentStatus.CREATED && payment.getStatus() != PaymentStatus.REQUIRES_ACTION) {
            return null;
        }
        Instant now = clock.instant();
        if (payment.isExpiredAt(now)) {
            return null;
        }
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        if (PaymentUpdater.customerAttempts(all) >= properties.getRouting().getMaxAttemptsPerPayment()
                || all.size() >= HARD_ATTEMPT_CAP) {
            return null;
        }
        int number = payment.nextAttemptNumber(now);
        String method = payment.getPaymentMethod() != null ? payment.getPaymentMethod() : chosenMethod;
        PaymentAttempt attempt = attempts.save(new PaymentAttempt(paymentId, connector.providerId(),
                connector.connectorId(), number, payment.getAmountMinor(), method, connector.mode(),
                connector.source(), now));
        String merchantName = merchants.findById(payment.getMerchantId()).map(Merchant::getName).orElse(null);
        String returnUrl = tokens.gatewayReturnUrl(paymentId, attempt.getId(), payment.getExpiresAt());
        String webhookUrl = connector.source() == CredentialSource.MERCHANT
                ? connectors.webhookUrl(connector.code(), connector.connectorId())
                : properties.getPublicApiUrl() + "/api/v1/webhooks/" + connector.code().code();
        CreatePaymentCommand command = new CreatePaymentCommand(paymentId, attempt.getId(), number,
                payment.getOrderId(), payment.getAmountMinor(), payment.getCurrency(), payment.getDescription(),
                method, payment.customer(), merchantName, returnUrl, returnUrl + "&cancelled=true",
                webhookUrl, payment.getExpiresAt(), payment.metadata());
        return new Prepared(attempt.getId(), command);
    }

    /** Returns false when the payment was closed while the gateway call ran, so the new gateway object is unwanted. */
    private boolean started(UUID paymentId, UUID attemptId, ResolvedConnector connector, CreateResult result,
                            long latency) {
        Payment payment = payments.lockById(paymentId).orElseThrow();
        PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
        Instant now = clock.instant();
        if (attempt.getStatus() != AttemptStatus.INITIATING) {
            // Closed meanwhile (payment cancelled or expired, or another attempt succeeded).
            attempt.started(result.providerReference(), result.nextAction(), result.rawStatus(), latency, now);
            attempt.finished(AttemptStatus.CANCELLED, "superseded", "The payment was closed while the gateway call ran.",
                    null, now);
            return false;
        }
        attempt.started(result.providerReference(), result.nextAction(), result.rawStatus(), latency, now);
        if (payment.getStatus() == PaymentStatus.CREATED || payment.getStatus() == PaymentStatus.REQUIRES_ACTION) {
            payment.requiresAction(connector.code().code(), connector.mode(), now);
            List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
            outbox.record(payment.getMerchantId(), "payment", paymentId, EventTypes.PAYMENT_REQUIRES_ACTION,
                    views.event(payment, all));
            return true;
        }
        attempt.finished(AttemptStatus.CANCELLED, "superseded", "The payment was closed while the gateway call ran.",
                null, now);
        return false;
    }

    private void recordError(UUID paymentId, UUID attemptId, GatewayException error, long latency) {
        tx.executeWithoutResult(status -> {
            payments.lockById(paymentId).orElseThrow();
            attempts.findById(attemptId).ifPresent(a -> {
                if (a.getStatus() == AttemptStatus.INITIATING) {
                    a.errored(error.failureCode(), error.getMessage(), latency, clock.instant());
                }
            });
        });
    }

    private void nothingStarted(UUID paymentId, GatewayException lastError) {
        Payment payment = payments.lockById(paymentId).orElseThrow();
        Instant now = clock.instant();
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        if (all.stream().anyMatch(a -> a.getStatus().isActive())) {
            return;
        }
        String code = lastError == null ? "attempts_exhausted" : lastError.failureCode();
        String message = lastError == null
                ? "No further attempts are allowed for this payment."
                : "No gateway could start the payment. Last error: " + lastError.getMessage();
        if (payment.getStatus() == PaymentStatus.CREATED) {
            payment.failed(code, message, now);
            outbox.record(payment.getMerchantId(), "payment", paymentId, EventTypes.PAYMENT_FAILED, views.event(payment, all));
        } else if (payment.getStatus() == PaymentStatus.REQUIRES_ACTION) {
            if (PaymentUpdater.customerAttempts(all) >= properties.getRouting().getMaxAttemptsPerPayment()
                    || all.size() >= HARD_ATTEMPT_CAP) {
                payment.failed(code, message, now);
                outbox.record(payment.getMerchantId(), "payment", paymentId, EventTypes.PAYMENT_FAILED,
                        views.event(payment, all));
            } else {
                payment.attemptFailed(code, message, now);
            }
        }
    }

    private void cancelQuietly(ResolvedConnector connector, UUID paymentId, UUID attemptId, String reference) {
        try {
            Payment payment = payments.findById(paymentId).orElseThrow();
            AttemptRef ref = new AttemptRef(paymentId, attemptId, reference, null, payment.getAmountMinor(),
                    payment.getCurrency());
            GatewayCode code = connector.code();
            gateways.call(code, () -> {
                gateways.adapter(code).cancel(connector.context(), ref);
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Could not cancel unwanted {} attempt {} of payment {}: {}", connector.code().code(), attemptId,
                    paymentId, e.getMessage());
        }
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
