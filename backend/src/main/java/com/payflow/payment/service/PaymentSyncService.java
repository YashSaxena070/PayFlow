package com.payflow.payment.service;

import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.GatewayException;
import com.payflow.provider.spi.StatusResult;
import com.payflow.refund.service.RefundService;
import com.payflow.common.error.PayflowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Brings FluxPay's view of a payment in line with the gateway: polls attempt status, applies statuses from
 * webhooks and customer returns, and runs the gateway calls a state change asks for (capture, cancelling a
 * superseded attempt, refunding a duplicate capture).
 */
@Service
public class PaymentSyncService {

    private static final Logger log = LoggerFactory.getLogger(PaymentSyncService.class);
    /** How far back final attempts are re-checked when syncing an unpaid payment (late successes). */
    private static final Duration LATE_SUCCESS_WINDOW = Duration.ofDays(3);

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final PaymentUpdater updater;
    private final GatewayInvoker gateways;
    private final RefundService refunds;
    private final Clock clock;

    public PaymentSyncService(PaymentRepository payments, PaymentAttemptRepository attempts, PaymentUpdater updater,
                              GatewayInvoker gateways, RefundService refunds, Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.updater = updater;
        this.gateways = gateways;
        this.refunds = refunds;
        this.clock = clock;
    }

    /** Polls every attempt whose outcome could still change: open ones, and recent closed ones of an unpaid payment. */
    public void syncPayment(UUID paymentId) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> PayflowException.notFound("Payment"));
        List<PaymentAttempt> all = attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        for (PaymentAttempt attempt : all) {
            boolean recheck = attempt.getStatus().isActive()
                    || (payment.getStatus() != PaymentStatus.SUCCEEDED
                    && attempt.getStatus() != AttemptStatus.ERROR
                    && attempt.getStatus() != AttemptStatus.SUCCEEDED
                    && attempt.getSubmittedAt().isAfter(clock.instant().minus(LATE_SUCCESS_WINDOW)));
            if (recheck) {
                syncAttempt(paymentId, attempt.getId(), "sync");
            }
        }
    }

    /** Fetches one attempt's status from its gateway and applies it. Returns false when the gateway could not tell. */
    public boolean syncAttempt(UUID paymentId, UUID attemptId, String source) {
        Payment payment = payments.findById(paymentId).orElseThrow();
        PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
        if (attempt.getProviderReference() == null || attempt.getCredentialSource() == null) {
            return false;
        }
        GatewayCode code = gateways.codeOf(attempt);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            StatusResult result = gateways.call(code,
                    () -> gateways.adapter(code).fetchStatus(context, GatewayInvoker.ref(payment, attempt)));
            apply(paymentId, attemptId, result, source);
            return true;
        } catch (GatewayException | PayflowException e) {
            log.info("Could not fetch {} status for payment {} attempt {}: {}", code.code(), paymentId, attemptId,
                    e.getMessage());
            return false;
        }
    }

    /** Applies a status a gateway reported through a webhook or a signed customer return. */
    public void apply(UUID paymentId, UUID attemptId, StatusResult result, String source) {
        run(updater.apply(paymentId, attemptId, result, source), 0);
    }

    /** Uses the signed result a gateway attached to the customer's return (PayU, Razorpay), if any. */
    public boolean applyReturn(UUID paymentId, UUID attemptId, Map<String, String> params) {
        Payment payment = payments.findById(paymentId).orElseThrow();
        PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
        if (attempt.getProviderReference() == null || attempt.getCredentialSource() == null || params.isEmpty()) {
            return false;
        }
        GatewayCode code = gateways.codeOf(attempt);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            Optional<StatusResult> result = gateways.adapter(code).parseReturn(context,
                    GatewayInvoker.ref(payment, attempt), params);
            if (result.isEmpty()) {
                return false;
            }
            apply(paymentId, attemptId, result.get(), "return");
            return true;
        } catch (GatewayException | PayflowException e) {
            log.info("Could not read the {} return for payment {}: {}", code.code(), paymentId, e.getMessage());
            return false;
        }
    }

    public void cancel(UUID paymentId, String reason) {
        run(updater.cancel(paymentId, reason), 0);
    }

    public void closeForRetry(UUID paymentId) {
        run(updater.closeForRetry(paymentId), 0);
    }

    public void expire(UUID paymentId) {
        run(updater.expire(paymentId), 0);
    }

    /** Runs the gateway calls a state change asked for. Errors are logged; polling and reconciliation follow up. */
    public void run(PaymentUpdater.FollowUps followUps, int depth) {
        if (followUps == null || followUps.isEmpty() || depth > 2) {
            return;
        }
        UUID paymentId = followUps.paymentId();
        if (followUps.captureAttemptId() != null) {
            capture(paymentId, followUps.captureAttemptId(), depth);
        }
        for (UUID attemptId : followUps.cancelAttemptIds()) {
            cancelAtGateway(paymentId, attemptId);
        }
        if (followUps.duplicateAttemptId() != null) {
            try {
                refunds.refundDuplicate(paymentId, followUps.duplicateAttemptId());
            } catch (RuntimeException e) {
                log.error("Automatic refund of duplicate capture failed for payment {} attempt {}", paymentId,
                        followUps.duplicateAttemptId(), e);
            }
        }
    }

    private void capture(UUID paymentId, UUID attemptId, int depth) {
        Payment payment = payments.findById(paymentId).orElseThrow();
        PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
        GatewayCode code = gateways.codeOf(attempt);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            StatusResult result = gateways.call(code,
                    () -> gateways.adapter(code).capture(context, GatewayInvoker.ref(payment, attempt)));
            run(updater.apply(paymentId, attemptId, result, "capture"), depth + 1);
        } catch (GatewayException | PayflowException e) {
            log.warn("Capture of {} attempt {} (payment {}) failed: {}. Polling will retry.", code.code(), attemptId,
                    paymentId, e.getMessage());
        }
    }

    private void cancelAtGateway(UUID paymentId, UUID attemptId) {
        Payment payment = payments.findById(paymentId).orElseThrow();
        PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow();
        if (attempt.getProviderReference() == null || attempt.getCredentialSource() == null) {
            return;
        }
        GatewayCode code = gateways.codeOf(attempt);
        try {
            GatewayContext context = gateways.contextFor(payment, attempt);
            gateways.call(code, () -> {
                gateways.adapter(code).cancel(context, GatewayInvoker.ref(payment, attempt));
                return null;
            });
        } catch (GatewayException | PayflowException e) {
            log.info("Could not close {} attempt {} of payment {} at the gateway: {}", code.code(), attemptId,
                    paymentId, e.getMessage());
        }
    }
}
