package com.payflow.payment.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.provider.spi.StatusResult;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.service.CaseRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * The payment state machine. Every change to a payment after it is created goes through here, under a row lock
 * on the payment, so webhooks, polling, customer returns and operator actions cannot race each other. Gateway
 * calls that a change requires (capture, cancelling a superseded attempt, refunding a duplicate) are returned as
 * {@link FollowUps} and run by the caller after the transaction commits.
 */
@Service
public class PaymentUpdater {

    private static final Logger log = LoggerFactory.getLogger(PaymentUpdater.class);

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final OutboxService outbox;
    private final CaseRecorder cases;
    private final PaymentViews views;
    private final ProviderCatalog catalog;
    private final PayflowProperties properties;
    private final Clock clock;

    public PaymentUpdater(PaymentRepository payments, PaymentAttemptRepository attempts, OutboxService outbox,
                          CaseRecorder cases, PaymentViews views, ProviderCatalog catalog, PayflowProperties properties,
                          Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.outbox = outbox;
        this.cases = cases;
        this.views = views;
        this.catalog = catalog;
        this.properties = properties;
        this.clock = clock;
    }

    /** Gateway calls to make once the state change has committed. */
    public record FollowUps(UUID paymentId, UUID captureAttemptId, List<UUID> cancelAttemptIds, UUID duplicateAttemptId) {

        public static FollowUps none(UUID paymentId) {
            return new FollowUps(paymentId, null, List.of(), null);
        }

        public boolean isEmpty() {
            return captureAttemptId == null && cancelAttemptIds.isEmpty() && duplicateAttemptId == null;
        }
    }

    /** Applies a status reported by the gateway (webhook, poll, customer return or capture response). */
    @Transactional
    public FollowUps apply(UUID paymentId, UUID attemptId, StatusResult result, String source) {
        Payment payment = lock(paymentId);
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        PaymentAttempt attempt = all.stream().filter(a -> a.getId().equals(attemptId)).findFirst()
                .orElseThrow(() -> PayflowException.notFound("Payment attempt"));
        Instant now = clock.instant();
        String connector = catalog.codeOf(attempt.getProviderId()).code();
        log.info("Payment {} attempt #{} ({}) <- {} from {} (payment {}, attempt {})", paymentId,
                attempt.getAttemptNumber(), connector, result.status(), source, payment.getStatus(), attempt.getStatus());
        return switch (result.status()) {
            case SUCCEEDED -> succeeded(payment, attempt, all, result, connector, now);
            case AUTHORIZED -> authorized(payment, attempt, all, result, connector, now);
            case PROCESSING -> processing(payment, attempt, all, result, connector, now);
            case PENDING -> pending(payment, attempt, all, result, now);
            case FAILED -> ended(payment, attempt, all, AttemptStatus.FAILED, result, now);
            case CANCELLED -> ended(payment, attempt, all, AttemptStatus.CANCELLED, result, now);
            case EXPIRED -> ended(payment, attempt, all, AttemptStatus.EXPIRED, result, now);
        };
    }

    /** Cancels a payment that is still waiting for the customer. */
    @Transactional
    public FollowUps cancel(UUID paymentId, String reason) {
        Payment payment = lock(paymentId);
        if (payment.getStatus() == PaymentStatus.CANCELLED) {
            return FollowUps.none(paymentId);
        }
        if (payment.getStatus() != PaymentStatus.CREATED && payment.getStatus() != PaymentStatus.REQUIRES_ACTION) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, HttpStatus.CONFLICT,
                    "A " + payment.getStatus().name().toLowerCase(Locale.ROOT) + " payment cannot be cancelled."
                            + (payment.getStatus() == PaymentStatus.PROCESSING
                            ? " The gateway is still confirming it; wait for the final result." : ""));
        }
        Instant now = clock.instant();
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        List<UUID> toCancel = closeActive(all, null, AttemptStatus.CANCELLED, "cancelled", reason, now);
        payment.cancelled(reason, now);
        outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_CANCELLED,
                views.event(payment, all));
        return new FollowUps(paymentId, null, toCancel, null);
    }

    /** The customer asked to try again: closes the open attempt so a new one can start. */
    @Transactional
    public FollowUps closeForRetry(UUID paymentId) {
        lock(paymentId);
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        if (all.stream().anyMatch(a -> a.getStatus() == AttemptStatus.PROCESSING || a.getStatus() == AttemptStatus.INITIATING)) {
            throw new PayflowException(ErrorCode.PAYMENT_NOT_RETRYABLE,
                    "The previous attempt is still being confirmed by the gateway. Refresh in a moment.");
        }
        List<UUID> toCancel = closeActive(all, null, AttemptStatus.CANCELLED, "replaced",
                "The customer chose to try again.", clock.instant());
        return new FollowUps(paymentId, null, toCancel, null);
    }

    /** Expires a payment whose time ran out while it was still waiting for the customer. */
    @Transactional
    public FollowUps expire(UUID paymentId) {
        Payment payment = lock(paymentId);
        Instant now = clock.instant();
        if ((payment.getStatus() != PaymentStatus.CREATED && payment.getStatus() != PaymentStatus.REQUIRES_ACTION)
                || !payment.isExpiredAt(now)) {
            return FollowUps.none(paymentId);
        }
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        List<UUID> toCancel = closeActive(all, null, AttemptStatus.EXPIRED, "expired",
                "The payment expired before the customer completed it.", now);
        payment.expired(now);
        outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_EXPIRED,
                views.event(payment, all));
        return new FollowUps(paymentId, null, toCancel, null);
    }

    /** An attempt stuck in INITIATING (the process stopped mid-call): the customer never saw it, so no money moved. */
    @Transactional
    public void abandonInitiation(UUID paymentId, UUID attemptId) {
        Payment payment = lock(paymentId);
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        PaymentAttempt attempt = all.stream().filter(a -> a.getId().equals(attemptId)).findFirst().orElse(null);
        if (attempt == null || attempt.getStatus() != AttemptStatus.INITIATING) {
            return;
        }
        Instant now = clock.instant();
        attempt.errored("initiation_interrupted", "FluxPay stopped before the gateway confirmed the payment.", 0, now);
        boolean otherActive = all.stream().anyMatch(a -> a != attempt && a.getStatus().isActive());
        if (payment.getStatus() == PaymentStatus.CREATED && !otherActive) {
            payment.failed("initiation_interrupted", "The payment could not be started. Create it again.", now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_FAILED,
                    views.event(payment, all));
        }
    }

    /** Marks an attempt as checked when its gateway could not be reached, so polling moves on to other attempts. */
    @Transactional
    public void touchAttempt(UUID paymentId, UUID attemptId) {
        lock(paymentId);
        attempts.findById(attemptId).ifPresent(a -> {
            if (a.getStatus().isActive()) {
                a.touch(clock.instant());
            }
        });
    }

    /** Opens a STALE_ATTEMPT case for an attempt that has been processing for longer than {@code staleAfter}. */
    @Transactional
    public boolean flagStale(UUID paymentId, UUID attemptId, Duration staleAfter) {
        Payment payment = lock(paymentId);
        PaymentAttempt attempt = attempts.findById(attemptId).orElse(null);
        Instant now = clock.instant();
        if (attempt == null || attempt.getStatus() != AttemptStatus.PROCESSING
                || attempt.getSubmittedAt().isAfter(now.minus(staleAfter))) {
            return false;
        }
        String connector = catalog.codeOf(attempt.getProviderId()).code();
        long minutes = Duration.between(attempt.getSubmittedAt(), now).toMinutes();
        return cases.openOnce(payment.getMerchantId(), paymentId, attemptId, null, CaseType.STALE_ATTEMPT,
                "SUCCEEDED or FAILED", attempt.getRawStatus(),
                "Attempt #" + attempt.getAttemptNumber() + " on " + connector + " has been processing for " + minutes
                        + " minutes. FluxPay keeps polling the gateway; confirm the outcome in the " + connector
                        + " dashboard if it does not settle.");
    }

    /** Operator decision from a reconciliation case. */
    @Transactional
    public FollowUps resolveManually(UUID paymentId, UUID attemptId, PaymentStatus target, String reason) {
        Payment payment = lock(paymentId);
        Instant now = clock.instant();
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        PaymentAttempt attempt = attemptId == null ? null
                : all.stream().filter(a -> a.getId().equals(attemptId)).findFirst().orElse(null);
        if (target == PaymentStatus.SUCCEEDED) {
            if (payment.getStatus() == PaymentStatus.SUCCEEDED && payment.getFailureCode() == null) {
                return FollowUps.none(paymentId);
            }
            if (attempt != null && attempt.getStatus() != AttemptStatus.SUCCEEDED) {
                attempt.succeeded(null, null, "manual", now);
            }
            if (attempt != null) {
                payment.succeeded(attempt.getId(), catalog.codeOf(attempt.getProviderId()).code(), attempt.getMode(),
                        attempt.getPaymentMethod(), now);
            } else {
                payment.resolvedManually(PaymentStatus.SUCCEEDED, reason, now);
            }
            List<UUID> toCancel = closeActive(all, attempt, AttemptStatus.CANCELLED, "superseded",
                    "Another attempt of this payment succeeded.", now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_SUCCEEDED,
                    views.event(payment, all));
            return new FollowUps(paymentId, null, toCancel, null);
        }
        if (payment.getStatus() == PaymentStatus.SUCCEEDED && payment.getFailureCode() == null) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, HttpStatus.CONFLICT,
                    "This payment succeeded. Refund it instead of marking it failed.");
        }
        if (attempt != null && attempt.getStatus() != AttemptStatus.FAILED) {
            attempt.finished(AttemptStatus.FAILED, "resolved_manually", reason, "manual", now);
        }
        List<UUID> toCancel = closeActive(all, null, AttemptStatus.CANCELLED, "resolved_manually", reason, now);
        payment.resolvedManually(PaymentStatus.FAILED, reason, now);
        outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_FAILED,
                views.event(payment, all));
        return new FollowUps(paymentId, null, toCancel, null);
    }

    // ------------------------------------------------------------------------------------------------------------

    private FollowUps succeeded(Payment payment, PaymentAttempt attempt, List<PaymentAttempt> all, StatusResult result,
                                String connector, Instant now) {
        if (attempt.getStatus() == AttemptStatus.SUCCEEDED) {
            attempt.recordTransaction(result.providerTransactionId(), now);
            return FollowUps.none(payment.getId());
        }
        boolean amountMismatch = (result.amountMinor() != null && result.amountMinor() != attempt.getAmountMinor())
                || (result.currency() != null && !result.currency().equalsIgnoreCase(payment.getCurrency()));
        attempt.succeeded(result.providerTransactionId(), result.paymentMethod(), result.rawStatus(), now);
        cases.autoResolveForAttempt(attempt.getId(), CaseType.STALE_ATTEMPT, "The gateway confirmed the payment.");

        if (amountMismatch) {
            String capturedCurrency = result.currency() == null ? payment.getCurrency()
                    : result.currency().toUpperCase(Locale.ROOT);
            long capturedAmount = result.amountMinor() == null ? attempt.getAmountMinor() : result.amountMinor();
            cases.open(payment.getMerchantId(), payment.getId(), attempt.getId(), null, CaseType.AMOUNT_MISMATCH,
                    "SUCCEEDED", "CAPTURED",
                    "The gateway captured " + format(capturedAmount, capturedCurrency) + " but the payment is for "
                            + format(attempt.getAmountMinor(), payment.getCurrency())
                            + ". Check the gateway dashboard, then mark the payment succeeded, or failed and refund it.");
            if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
                payment.heldForReview(connector, attempt.getMode(), "amount_mismatch",
                        "The captured amount differs from the payment amount. Held for review.", now);
                outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_PROCESSING,
                        views.event(payment, all));
            }
            return FollowUps.none(payment.getId());
        }

        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            if (!attempt.getId().equals(payment.getSucceededAttemptId())) {
                cases.open(payment.getMerchantId(), payment.getId(), attempt.getId(), null, CaseType.DUPLICATE_CAPTURE,
                        "REFUNDED", "SUCCEEDED",
                        "Attempt #" + attempt.getAttemptNumber() + " on " + connector
                                + " also captured this payment after another attempt had succeeded. FluxPay is "
                                + "refunding the duplicate automatically.");
                return new FollowUps(payment.getId(), null, List.of(), attempt.getId());
            }
            return FollowUps.none(payment.getId());
        }

        PaymentStatus previous = payment.getStatus();
        payment.succeeded(attempt.getId(), connector, attempt.getMode(), attempt.getPaymentMethod(), now);
        List<UUID> toCancel = closeActive(all, attempt, AttemptStatus.CANCELLED, "superseded",
                "Another attempt of this payment succeeded.", now);
        outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_SUCCEEDED,
                views.event(payment, all));
        if (previous == PaymentStatus.CANCELLED || previous == PaymentStatus.EXPIRED) {
            cases.open(payment.getMerchantId(), payment.getId(), attempt.getId(), null, CaseType.STATUS_MISMATCH,
                    previous.name(), "SUCCEEDED",
                    "The customer paid after the payment was " + previous.name().toLowerCase(Locale.ROOT)
                            + ". Fulfil the order, or refund the payment.");
        }
        return new FollowUps(payment.getId(), null, toCancel, null);
    }

    private FollowUps authorized(Payment payment, PaymentAttempt attempt, List<PaymentAttempt> all, StatusResult result,
                                 String connector, Instant now) {
        if (attempt.getStatus() == AttemptStatus.SUCCEEDED) {
            return FollowUps.none(payment.getId());
        }
        // Money is reserved on the customer's account: capture it, even for an attempt FluxPay had given up on.
        attempt.processing(result.rawStatus(), result.providerTransactionId(), now);
        markProcessing(payment, all, connector, attempt, now);
        return new FollowUps(payment.getId(), attempt.getId(), List.of(), null);
    }

    private FollowUps processing(Payment payment, PaymentAttempt attempt, List<PaymentAttempt> all, StatusResult result,
                                 String connector, Instant now) {
        if (attempt.getStatus() == AttemptStatus.SUCCEEDED) {
            return FollowUps.none(payment.getId());
        }
        if (attempt.getStatus() == AttemptStatus.PROCESSING) {
            attempt.recordTransaction(result.providerTransactionId(), now);
            attempt.touch(now);
        } else {
            // Also re-opens an attempt FluxPay had closed: the gateway says money may still be moving.
            attempt.processing(result.rawStatus(), result.providerTransactionId(), now);
        }
        markProcessing(payment, all, connector, attempt, now);
        return FollowUps.none(payment.getId());
    }

    private void markProcessing(Payment payment, List<PaymentAttempt> all, String connector, PaymentAttempt attempt,
                                Instant now) {
        if (payment.getStatus() == PaymentStatus.CREATED || payment.getStatus() == PaymentStatus.REQUIRES_ACTION) {
            payment.processing(connector, attempt.getMode(), now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_PROCESSING,
                    views.event(payment, all));
        }
    }

    private FollowUps pending(Payment payment, PaymentAttempt attempt, List<PaymentAttempt> all, StatusResult result,
                              Instant now) {
        if (attempt.getStatus() != AttemptStatus.REQUIRES_ACTION) {
            attempt.touch(now);
            return FollowUps.none(payment.getId());
        }
        boolean newDecline = result.failureCode() != null
                && !(result.failureCode().equals(attempt.getFailureCode())
                && Objects.equals(result.failureMessage(), attempt.getFailureMessage()));
        if (!newDecline) {
            attempt.touch(now);
            return FollowUps.none(payment.getId());
        }
        // The customer's try was declined but the gateway page stays open for another try.
        attempt.declined(result.failureCode(), result.failureMessage(), result.rawStatus(), now);
        if (payment.getStatus().isOpen()) {
            payment.attemptFailed(result.failureCode(), result.failureMessage(), now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_ATTEMPT_FAILED,
                    views.event(payment, all));
        }
        return FollowUps.none(payment.getId());
    }

    private FollowUps ended(Payment payment, PaymentAttempt attempt, List<PaymentAttempt> all, AttemptStatus target,
                            StatusResult result, Instant now) {
        if (!attempt.getStatus().isActive()) {
            // Already final; a late or repeated message never downgrades an attempt.
            return FollowUps.none(payment.getId());
        }
        String code = result.failureCode() != null ? result.failureCode() : switch (target) {
            case CANCELLED -> "cancelled_by_customer";
            case EXPIRED -> "gateway_session_expired";
            default -> "payment_failed";
        };
        String message = result.failureMessage() != null ? result.failureMessage() : switch (target) {
            case CANCELLED -> "The customer cancelled the payment on the gateway page.";
            case EXPIRED -> "The gateway session expired before the customer paid.";
            default -> "The gateway declined the payment.";
        };
        attempt.finished(target, code, message, result.rawStatus(), now);
        cases.autoResolveForAttempt(attempt.getId(), CaseType.STALE_ATTEMPT,
                "The gateway reported the attempt as " + target.name().toLowerCase(Locale.ROOT) + ".");
        if (payment.getStatus().isFinal()) {
            return FollowUps.none(payment.getId());
        }
        boolean otherActive = all.stream().anyMatch(a -> a != attempt && a.getStatus().isActive());
        if (otherActive) {
            return FollowUps.none(payment.getId());
        }
        if (payment.isExpiredAt(now)) {
            payment.expired(now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_EXPIRED,
                    views.event(payment, all));
        } else if (customerAttempts(all) >= properties.getRouting().getMaxAttemptsPerPayment()) {
            payment.failed(code, message, now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_FAILED,
                    views.event(payment, all));
        } else {
            payment.attemptFailed(code, message, now);
            outbox.record(payment.getMerchantId(), "payment", payment.getId(), EventTypes.PAYMENT_ATTEMPT_FAILED,
                    views.event(payment, all));
        }
        return FollowUps.none(payment.getId());
    }

    /** Closes the active attempts other than {@code keep} and returns those the gateway may still show. */
    private static List<UUID> closeActive(List<PaymentAttempt> all, PaymentAttempt keep, AttemptStatus target,
                                          String code, String message, Instant now) {
        return all.stream()
                .filter(a -> a != keep && a.getStatus().isActive())
                .peek(a -> a.finished(target, code, message, null, now))
                .filter(a -> a.getProviderReference() != null)
                .map(PaymentAttempt::getId)
                .toList();
    }

    /** Attempts that reached the customer; gateway errors before that do not count against the limit. */
    static long customerAttempts(List<PaymentAttempt> all) {
        return all.stream().filter(a -> a.getStatus() != AttemptStatus.ERROR && a.getStatus() != AttemptStatus.INITIATING)
                .count();
    }

    private Payment lock(UUID paymentId) {
        return payments.lockById(paymentId).orElseThrow(() -> PayflowException.notFound("Payment"));
    }

    private static String format(long minor, String currency) {
        try {
            return Money.toMajorString(minor, currency) + " " + currency;
        } catch (RuntimeException e) {
            return minor + " " + currency;
        }
    }
}
