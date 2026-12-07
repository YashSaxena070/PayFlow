package com.payflow.refund.service;

import com.payflow.common.crypto.Hashing;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.common.web.Pages;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.service.GatewayInvoker;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.GatewayException;
import com.payflow.provider.spi.GatewayRefundStatus;
import com.payflow.provider.spi.RefundCommand;
import com.payflow.provider.spi.RefundResult;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.service.CaseRecorder;
import com.payflow.refund.domain.Refund;
import com.payflow.refund.domain.RefundStatus;
import com.payflow.refund.dto.CreateRefundRequest;
import com.payflow.refund.dto.RefundResponse;
import com.payflow.refund.repository.RefundRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Refunds. The refundable balance is reserved under the payment's row lock before the gateway is called, so
 * concurrent refunds can never exceed the captured amount. The gateway call runs outside any transaction; when
 * its outcome is unknown (timeout) the refund stays PENDING and is looked up later.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final TransactionTemplate tx;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final GatewayInvoker gateways;
    private final OutboxService outbox;
    private final CaseRecorder cases;
    private final Clock clock;

    public RefundService(PlatformTransactionManager transactionManager, PaymentRepository payments,
                         PaymentAttemptRepository attempts, RefundRepository refunds, GatewayInvoker gateways,
                         OutboxService outbox, CaseRecorder cases, Clock clock) {
        this.tx = new TransactionTemplate(transactionManager);
        this.payments = payments;
        this.attempts = attempts;
        this.refunds = refunds;
        this.gateways = gateways;
        this.outbox = outbox;
        this.cases = cases;
        this.clock = clock;
    }

    public record CreatedRefund(RefundResponse refund, boolean replayed) {
    }

    public CreatedRefund create(UUID merchantId, UUID paymentId, CreateRefundRequest request, String idempotencyKey,
                                String actor) {
        String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().strip();
        String hash = Hashing.sha256Hex("refund|" + paymentId + "|" + request.amount() + "|" + reason);
        Optional<CreatedRefund> replay = replay(merchantId, idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        UUID refundId;
        try {
            refundId = tx.execute(status -> reserve(merchantId, paymentId, request.amount(), reason, idempotencyKey,
                    hash, actor));
        } catch (DataIntegrityViolationException e) {
            return replay(merchantId, idempotencyKey, hash).orElseThrow(() -> e);
        }
        submit(refundId);
        return new CreatedRefund(RefundResponse.from(refunds.findById(refundId).orElseThrow()), false);
    }

    /** Refunds a duplicate capture in full. Safe to call more than once for the same attempt. */
    public void refundDuplicate(UUID paymentId, UUID attemptId) {
        String key = "duplicate-capture:" + attemptId;
        Payment payment = payments.findById(paymentId).orElseThrow();
        if (refunds.findByMerchantIdAndIdempotencyKey(payment.getMerchantId(), key).isPresent()) {
            return;
        }
        UUID refundId;
        try {
            refundId = tx.execute(status -> {
                Payment locked = payments.lockById(paymentId).orElseThrow();
                PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
                long refunded = refunds.sumByAttemptExcludingStatus(attemptId, RefundStatus.FAILED);
                long amount = attempt.getAmountMinor() - refunded;
                if (amount <= 0) {
                    return null;
                }
                Refund refund = refunds.save(new Refund(paymentId, locked.getMerchantId(), attemptId, amount,
                        locked.getCurrency(), key, null, gateways.codeOf(attempt).code(), "duplicate", "system",
                        clock.instant()));
                outbox.record(locked.getMerchantId(), "refund", refund.getId(), EventTypes.REFUND_CREATED,
                        RefundResponse.from(refund));
                return refund.getId();
            });
        } catch (DataIntegrityViolationException e) {
            return;
        }
        if (refundId != null) {
            log.warn("Refunding duplicate capture of payment {} (attempt {})", paymentId, attemptId);
            submit(refundId);
        }
    }

    /** Asks the gateway for the refund's current state. */
    public RefundResponse sync(UUID merchantId, UUID refundId) {
        Refund refund = refunds.findByIdAndMerchantId(refundId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Refund"));
        if (refund.getStatus() == RefundStatus.PENDING) {
            lookup(refund.getId());
        }
        return RefundResponse.from(refunds.findById(refundId).orElseThrow());
    }

    /** Looks up a pending refund at the gateway (used by the sync endpoint and the reconciliation job). */
    public void lookup(UUID refundId) {
        Refund refund = refunds.findById(refundId).orElseThrow();
        if (refund.getStatus() != RefundStatus.PENDING) {
            return;
        }
        Payment payment = payments.findById(refund.getPaymentId()).orElseThrow();
        PaymentAttempt attempt = attempts.findById(refund.getAttemptId()).orElseThrow();
        if (refund.getProviderRefundReference() == null && refund.getUpdatedAt().isBefore(clock.instant().minusSeconds(60))
                && refund.getCompletedAt() == null && neverSubmitted(refund)) {
            submit(refundId);
            return;
        }
        GatewayCode code = gateways.codeOf(attempt);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            Optional<RefundResult> result = gateways.call(code,
                    () -> gateways.adapter(code).fetchRefund(context, command(refund, payment, attempt)));
            if (result.isPresent()) {
                applyGatewayResult(refundId, result.get(), "poll");
            } else {
                touch(refundId);
            }
        } catch (GatewayException | PayflowException e) {
            log.info("Could not look up refund {} at {}: {}", refundId, code.code(), e.getMessage());
            touch(refundId);
        }
    }

    /** Applies a refund status reported by the gateway (API response, lookup or webhook) in its own transaction. */
    public void applyGatewayResult(UUID refundId, RefundResult result, String source) {
        tx.executeWithoutResult(status -> apply(refundId, result, source));
    }

    /** Opens a REFUND_STUCK case for a refund still pending {@code stuckAfter} after it was requested. */
    public boolean flagIfStuck(UUID refundId, Duration stuckAfter) {
        Boolean opened = tx.execute(status -> {
            UUID paymentId = refunds.findPaymentIdById(refundId).orElse(null);
            if (paymentId == null) {
                return false;
            }
            payments.lockById(paymentId);
            Refund refund = refunds.findById(refundId).orElseThrow();
            Instant now = clock.instant();
            if (refund.getStatus() != RefundStatus.PENDING || refund.getCreatedAt().isAfter(now.minus(stuckAfter))) {
                return false;
            }
            long hours = Duration.between(refund.getCreatedAt(), now).toHours();
            return cases.openOnce(refund.getMerchantId(), paymentId, refund.getAttemptId(), refundId,
                    CaseType.REFUND_STUCK, "SUCCEEDED", "PENDING",
                    "Refund of " + refund.getCurrency() + " " + Money.toMajorString(refund.getAmountMinor(), refund.getCurrency()) + " on "
                            + refund.getProviderCode() + " has been pending for " + hours
                            + " hours. Check its status in the gateway dashboard.");
        });
        return Boolean.TRUE.equals(opened);
    }

    /** Records that the refund was checked, under the payment lock like every other refund change. */
    private void touch(UUID refundId) {
        tx.executeWithoutResult(status -> refunds.findPaymentIdById(refundId).ifPresent(paymentId -> {
            payments.lockById(paymentId);
            refunds.findById(refundId).ifPresent(r -> r.touch(clock.instant()));
        }));
    }

    private void apply(UUID refundId, RefundResult result, String source) {
        UUID paymentId = refunds.findPaymentIdById(refundId).orElseThrow(() -> PayflowException.notFound("Refund"));
        Payment payment = payments.lockById(paymentId).orElseThrow();
        Refund refund = refunds.findById(refundId).orElseThrow();
        Instant now = clock.instant();
        log.info("Refund {} <- {} from {} (currently {})", refundId, result.status(), source, refund.getStatus());
        switch (result.status()) {
            case PENDING -> refund.submitted(result.providerRefundReference(), now);
            case SUCCEEDED -> {
                if (refund.getStatus() == RefundStatus.SUCCEEDED) {
                    return;
                }
                refund.succeeded(result.providerRefundReference(), now);
                if (refund.getAttemptId() != null && refund.getAttemptId().equals(payment.getSucceededAttemptId())) {
                    payment.refunded(refund.getAmountMinor(), now);
                }
                cases.autoResolveForRefund(refund.getId(), CaseType.REFUND_STUCK, "The gateway confirmed the refund.");
                outbox.record(refund.getMerchantId(), "refund", refund.getId(), EventTypes.REFUND_SUCCEEDED,
                        RefundResponse.from(refund));
            }
            case FAILED -> {
                if (refund.getStatus() != RefundStatus.PENDING) {
                    return;
                }
                refund.failed(result.failureCode() != null ? result.failureCode() : "refund_failed",
                        result.failureMessage() != null ? result.failureMessage() : "The gateway rejected the refund.",
                        now);
                cases.autoResolveForRefund(refund.getId(), CaseType.REFUND_STUCK, "The gateway rejected the refund.");
                outbox.record(refund.getMerchantId(), "refund", refund.getId(), EventTypes.REFUND_FAILED,
                        RefundResponse.from(refund));
            }
        }
    }

    @Transactional(readOnly = true)
    public RefundResponse get(UUID merchantId, UUID refundId) {
        return RefundResponse.from(refunds.findByIdAndMerchantId(refundId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Refund")));
    }

    @Transactional(readOnly = true)
    public List<RefundResponse> forPayment(UUID merchantId, UUID paymentId) {
        payments.findByIdAndMerchantId(paymentId, merchantId).orElseThrow(() -> PayflowException.notFound("Payment"));
        return refunds.findByPaymentIdOrderByCreatedAtAsc(paymentId).stream().map(RefundResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<RefundResponse> list(UUID merchantId, RefundStatus status, UUID paymentId, Integer page,
                                             Integer size) {
        return PageResponse.of(refunds.search(merchantId, status, paymentId, Pages.newestFirst(page, size)),
                RefundResponse::from);
    }

    // ------------------------------------------------------------------------------------------------------------

    private Optional<CreatedRefund> replay(UUID merchantId, String key, String hash) {
        return refunds.findByMerchantIdAndIdempotencyKey(merchantId, key).map(existing -> {
            if (existing.getRequestHash() == null || !existing.getRequestHash().equals(hash)) {
                throw new PayflowException(ErrorCode.IDEMPOTENCY_CONFLICT,
                        "This Idempotency-Key was already used for a different refund");
            }
            return new CreatedRefund(RefundResponse.from(existing), true);
        });
    }

    private UUID reserve(UUID merchantId, UUID paymentId, Long requested, String reason, String key, String hash,
                         String actor) {
        Payment payment = payments.lockById(paymentId).filter(p -> p.getMerchantId().equals(merchantId))
                .orElseThrow(() -> PayflowException.notFound("Payment"));
        if (payment.getStatus() != PaymentStatus.SUCCEEDED || payment.getSucceededAttemptId() == null) {
            throw new PayflowException(ErrorCode.PAYMENT_NOT_REFUNDABLE,
                    "Only succeeded payments can be refunded; this payment is " + payment.getStatus().name().toLowerCase());
        }
        PaymentAttempt attempt = attempts.findById(payment.getSucceededAttemptId()).orElseThrow();
        long reserved = refunds.sumByAttemptExcludingStatus(attempt.getId(), RefundStatus.FAILED);
        long available = payment.getAmountMinor() - reserved;
        if (available <= 0) {
            throw new PayflowException(ErrorCode.PAYMENT_NOT_REFUNDABLE, "This payment is already fully refunded"
                    + (reserved > payment.getAmountRefundedMinor() ? " (some refunds are still pending)" : ""));
        }
        long amount = requested == null ? available : requested;
        if (amount > available) {
            throw new PayflowException(ErrorCode.REFUND_EXCEEDS_BALANCE, "At most "
                    + Money.toMajorString(available, payment.getCurrency()) + " " + payment.getCurrency()
                    + " can still be refunded");
        }
        Refund refund = refunds.save(new Refund(paymentId, merchantId, attempt.getId(), amount, payment.getCurrency(),
                key, hash, gateways.codeOf(attempt).code(), reason, actor, clock.instant()));
        refunds.flush();
        outbox.record(merchantId, "refund", refund.getId(), EventTypes.REFUND_CREATED, RefundResponse.from(refund));
        return refund.getId();
    }

    private void submit(UUID refundId) {
        Refund refund = refunds.findById(refundId).orElseThrow();
        Payment payment = payments.findById(refund.getPaymentId()).orElseThrow();
        PaymentAttempt attempt = attempts.findById(refund.getAttemptId()).orElseThrow();
        GatewayCode code = gateways.codeOf(attempt);
        touch(refundId);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            RefundResult result = gateways.call(code,
                    () -> gateways.adapter(code).refund(context, command(refund, payment, attempt)));
            applyGatewayResult(refundId, result, "api");
        } catch (GatewayException e) {
            if (e.kind().outcomeUnknown()) {
                log.warn("Refund {} outcome unknown at {} ({}); it stays pending and will be looked up", refundId,
                        code.code(), e.getMessage());
                return;
            }
            log.warn("{} rejected refund {}: {}", code.code(), refundId, e.getMessage());
            applyGatewayResult(refundId, new RefundResult(GatewayRefundStatus.FAILED, null,
                    e.failureCode(), e.getMessage(), null), "api");
        } catch (PayflowException e) {
            applyGatewayResult(refundId, new RefundResult(GatewayRefundStatus.FAILED, null,
                    e.getErrorCode().name().toLowerCase(), e.getMessage(), null), "api");
        }
    }

    private static boolean neverSubmitted(Refund refund) {
        return refund.getProviderRefundReference() == null && refund.getCreatedAt().equals(refund.getUpdatedAt());
    }

    private static RefundCommand command(Refund refund, Payment payment, PaymentAttempt attempt) {
        return new RefundCommand(refund.getId(), payment.getId(), attempt.getId(), attempt.getProviderReference(),
                attempt.getProviderTransactionId(), refund.getProviderRefundReference(), refund.getAmountMinor(),
                refund.getCurrency(), refund.getReason());
    }
}
