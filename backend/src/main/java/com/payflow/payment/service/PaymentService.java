package com.payflow.payment.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.common.money.Money;
import com.payflow.common.web.Pages;
import com.payflow.common.web.Urls;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.repository.MerchantRepository;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.dto.CreatePaymentRequest;
import com.payflow.payment.dto.CustomerRequest;
import com.payflow.payment.dto.PaymentResponse;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.PaymentMethods;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.routing.engine.RoutingDecision;
import com.payflow.routing.engine.RoutingInput;
import com.payflow.routing.service.RoutingService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.payflow.provider.adapter.AdapterSupport.compact;

/** Creating, reading, cancelling and syncing payments for the merchant API and dashboard. */
@Service
public class PaymentService {

    private static final Pattern METADATA_KEY = Pattern.compile("[A-Za-z0-9_.-]{1,40}");
    private static final int MAX_METADATA_KEYS = 20;

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final RoutingService routing;
    private final PaymentInitiator initiator;
    private final PaymentSyncService sync;
    private final PaymentViews views;
    private final CheckoutTokens tokens;
    private final OutboxService outbox;
    private final TransactionTemplate tx;
    private final PayflowProperties properties;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, PaymentAttemptRepository attempts, MerchantRepository merchants,
                          RoutingService routing, PaymentInitiator initiator, PaymentSyncService sync,
                          PaymentViews views, CheckoutTokens tokens, OutboxService outbox,
                          PlatformTransactionManager transactionManager, PayflowProperties properties, Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.merchants = merchants;
        this.routing = routing;
        this.initiator = initiator;
        this.sync = sync;
        this.views = views;
        this.tokens = tokens;
        this.outbox = outbox;
        this.tx = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    public record CreatedPayment(PaymentResponse payment, boolean replayed) {
    }

    /** What makes two create requests "the same request" for idempotency. */
    private record Fingerprint(long amount, String currency, String orderId, String description, String paymentMethod,
                               CustomerInfo customer, String returnUrl, Map<String, String> metadata, String connector,
                               Integer expiresInMinutes) {
    }

    public CreatedPayment create(UUID merchantId, CreatePaymentRequest request, String idempotencyKey) {
        Merchant merchant = merchants.findById(merchantId).orElseThrow(() -> PayflowException.notFound("Merchant"));
        long amount = request.amount();
        if (amount <= 0 || amount > Money.MAX_AMOUNT_MINOR) {
            throw PayflowException.validation("amount must be between 1 and " + Money.MAX_AMOUNT_MINOR + " minor units");
        }
        String currency = Money.normalizeCurrency(request.currency());
        String method = PaymentMethods.normalize(request.paymentMethod());
        CustomerInfo customer = customer(request.customer());
        Map<String, String> metadata = metadata(request.metadata());
        String returnUrl = returnUrl(request.returnUrl(), merchant);
        GatewayCode connector = request.connector() == null || request.connector().isBlank() ? null
                : GatewayCode.find(request.connector())
                .orElseThrow(() -> PayflowException.validation("Unknown connector '" + request.connector() + "'"));
        String orderId = blankToNull(request.orderId());
        String description = blankToNull(request.description());
        Duration ttl = request.expiresInMinutes() == null ? properties.getCheckout().getSessionTtl()
                : Duration.ofMinutes(request.expiresInMinutes());

        String hash = Hashing.sha256Hex(Json.write(new Fingerprint(amount, currency, orderId, description, method,
                customer, returnUrl, metadata, connector == null ? null : connector.code(), request.expiresInMinutes())));
        Optional<CreatedPayment> replay = replay(merchantId, idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }

        RoutingDecision decision = routing.decide(merchantId, new RoutingInput(amount, currency, method, customer,
                metadata, connector, Set.of()));
        if (decision.isEmpty()) {
            throw new PayflowException(ErrorCode.NO_ELIGIBLE_CONNECTOR, decision.summary(),
                    decision.excluded().stream().map(e -> e.connector() + ": " + e.reason()).toList());
        }

        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        String secret = tokens.clientSecret(id);
        try {
            tx.executeWithoutResult(status -> {
                Payment payment = new Payment(id, merchantId, orderId != null ? orderId : "order_" + compact(id).substring(0, 16),
                        amount, currency, method, description, customer, returnUrl, metadata, idempotencyKey, hash,
                        CheckoutTokens.hash(secret), now.plus(ttl), now);
                payment.routed(decision.strategy().name(), decision.ruleId(), Json.write(decision.explanation()));
                payments.saveAndFlush(payment);
                outbox.record(merchantId, "payment", id, EventTypes.PAYMENT_CREATED, views.event(payment, List.of()));
            });
        } catch (DataIntegrityViolationException e) {
            return replay(merchantId, idempotencyKey, hash).orElseThrow(() -> e);
        }
        initiator.initiate(id, decision.route());
        Payment payment = payments.findById(id).orElseThrow();
        return new CreatedPayment(views.detail(payment, attempts.findByPaymentIdOrderByAttemptNumberAsc(id), secret), false);
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(UUID merchantId, UUID paymentId) {
        Payment payment = find(merchantId, paymentId);
        return views.detail(payment, attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId), null);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> list(UUID merchantId, String status, String connector, String currency,
                                              String method, String query, Instant from, Instant to, Integer page,
                                              Integer size) {
        Specification<Payment> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("merchantId"), merchantId));
            if (status != null && !status.isBlank()) {
                List<PaymentStatus> statuses = Arrays.stream(status.split(","))
                        .map(s -> parseStatus(s.strip())).toList();
                predicates.add(root.get("status").in(statuses));
            }
            if (connector != null && !connector.isBlank()) {
                predicates.add(cb.equal(root.get("connectorCode"), connector.strip().toLowerCase(Locale.ROOT)));
            }
            if (currency != null && !currency.isBlank()) {
                predicates.add(cb.equal(root.get("currency"), currency.strip().toUpperCase(Locale.ROOT)));
            }
            if (method != null && !method.isBlank()) {
                predicates.add(cb.equal(root.get("paymentMethod"), method.strip().toUpperCase(Locale.ROOT)));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to));
            }
            if (query != null && !query.isBlank()) {
                String q = query.strip();
                List<Predicate> any = new ArrayList<>();
                parseUuid(q).ifPresent(uuid -> any.add(cb.equal(root.get("id"), uuid)));
                String like = "%" + q.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                        .replace("_", "\\_") + "%";
                any.add(cb.like(cb.lower(root.get("orderId")), like, '\\'));
                any.add(cb.like(cb.lower(root.get("customerEmail")), like, '\\'));
                predicates.add(cb.or(any.toArray(Predicate[]::new)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<Payment> result = payments.findAll(spec, Pages.newestFirst(page, size));
        return PageResponse.of(result, views::summary);
    }

    public PaymentResponse cancel(UUID merchantId, UUID paymentId, String reason) {
        find(merchantId, paymentId);
        sync.cancel(paymentId, reason == null || reason.isBlank() ? "Cancelled by the merchant." : reason.strip());
        return detail(paymentId);
    }

    public PaymentResponse syncNow(UUID merchantId, UUID paymentId) {
        find(merchantId, paymentId);
        sync.syncPayment(paymentId);
        return detail(paymentId);
    }

    // ------------------------------------------------------------------------------------------------------------

    private PaymentResponse detail(UUID paymentId) {
        Payment payment = payments.findById(paymentId).orElseThrow();
        return views.detail(payment, attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId), null);
    }

    private Payment find(UUID merchantId, UUID paymentId) {
        return payments.findByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Payment"));
    }

    private Optional<CreatedPayment> replay(UUID merchantId, String key, String hash) {
        return payments.findByMerchantIdAndIdempotencyKey(merchantId, key).map(existing -> {
            if (!existing.getRequestHash().equals(hash)) {
                throw new PayflowException(ErrorCode.IDEMPOTENCY_CONFLICT,
                        "This Idempotency-Key was already used to create a different payment");
            }
            List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(existing.getId());
            return new CreatedPayment(views.detail(existing, all, tokens.clientSecret(existing.getId())), true);
        });
    }

    private CustomerInfo customer(CustomerRequest request) {
        if (request == null) {
            return null;
        }
        String id = blankToNull(request.id());
        String name = blankToNull(request.name());
        String email = request.email() == null || request.email().isBlank() ? null
                : request.email().strip().toLowerCase(Locale.ROOT);
        String phone = request.phone() == null || request.phone().isBlank() ? null
                : request.phone().strip().replaceAll("[ ()-]", "");
        if (id == null && name == null && email == null && phone == null) {
            return null;
        }
        return new CustomerInfo(id, name, email, phone);
    }

    private static Map<String, String> metadata(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        if (metadata.size() > MAX_METADATA_KEYS) {
            throw PayflowException.validation("metadata can have at most " + MAX_METADATA_KEYS + " keys");
        }
        Map<String, String> sorted = new TreeMap<>();
        metadata.forEach((key, value) -> {
            if (key == null || !METADATA_KEY.matcher(key).matches()) {
                throw PayflowException.validation("metadata keys may use letters, digits, '_', '-' and '.', up to 40 characters");
            }
            if (value == null || value.length() > 500) {
                throw PayflowException.validation("metadata values must be set and at most 500 characters");
            }
            sorted.put(key, value);
        });
        return sorted;
    }

    private String returnUrl(String requested, Merchant merchant) {
        String url = blankToNull(requested);
        if (url == null) {
            return merchant.getDefaultReturnUrl();
        }
        String validated = Urls.requireHttpUrl(url, "returnUrl");
        if (properties.isProduction() && !Urls.isHttps(validated)) {
            throw PayflowException.validation("returnUrl must use https");
        }
        return validated;
    }

    private static PaymentStatus parseStatus(String value) {
        try {
            return PaymentStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw PayflowException.validation("Unknown payment status '" + value + "'");
        }
    }

    private static Optional<UUID> parseUuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
