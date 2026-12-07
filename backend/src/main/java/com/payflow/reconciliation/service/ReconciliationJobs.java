package com.payflow.reconciliation.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.jobs.JobLockService;
import com.payflow.notification.repository.WebhookDeliveryRepository;
import com.payflow.outbox.repository.OutboxEventRepository;
import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.service.PaymentSyncService;
import com.payflow.payment.service.PaymentUpdater;
import com.payflow.refund.domain.RefundStatus;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.refund.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Background reconciliation. Webhooks are the fast path, but they can be late, lost or not configured; these
 * sweeps make every payment reach a final state anyway:
 * <ul>
 *   <li>attempts interrupted mid-initiation (the process stopped during the gateway call) are closed;</li>
 *   <li>payments past their expiry are checked one last time with the gateway and expired;</li>
 *   <li>attempts not heard from recently are polled at their gateway;</li>
 *   <li>attempts processing for too long and refunds pending for too long open reconciliation cases;</li>
 *   <li>old relayed events and finished webhook deliveries are deleted.</li>
 * </ul>
 * Each sweep holds a cluster-wide lock, so only one instance runs it at a time.
 */
@Component
public class ReconciliationJobs {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJobs.class);
    private static final List<AttemptStatus> POLLED = List.of(AttemptStatus.REQUIRES_ACTION, AttemptStatus.PROCESSING);
    private static final List<PaymentStatus> EXPIRABLE = List.of(PaymentStatus.CREATED, PaymentStatus.REQUIRES_ACTION);
    private static final Duration SWEEP_BUDGET = Duration.ofSeconds(90);
    private static final Duration LOCK_TTL = Duration.ofMinutes(5);

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final OutboxEventRepository outboxEvents;
    private final WebhookDeliveryRepository deliveries;
    private final PaymentUpdater updater;
    private final PaymentSyncService sync;
    private final RefundService refundService;
    private final JobLockService locks;
    private final PayflowProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ReconciliationJobs(PaymentRepository payments, PaymentAttemptRepository attempts, RefundRepository refunds,
                              OutboxEventRepository outboxEvents, WebhookDeliveryRepository deliveries,
                              PaymentUpdater updater, PaymentSyncService sync, RefundService refundService,
                              JobLockService locks, PayflowProperties properties,
                              PlatformTransactionManager transactionManager, Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.refunds = refunds;
        this.outboxEvents = outboxEvents;
        this.deliveries = deliveries;
        this.updater = updater;
        this.sync = sync;
        this.refundService = refundService;
        this.locks = locks;
        this.properties = properties;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public void sweepPayments() {
        locks.runExclusively("reconciliation.payments", LOCK_TTL, () -> {
            long deadline = System.nanoTime() + SWEEP_BUDGET.toNanos();
            int abandoned = abandonInterruptedInitiations();
            int expired = expireDuePayments(deadline);
            int polled = pollQuietAttempts(deadline);
            int flagged = flagStaleAttempts();
            if (abandoned + expired + polled + flagged > 0) {
                log.info("Payment sweep: {} interrupted attempts closed, {} payments expired, {} attempts polled, "
                        + "{} stale attempts flagged", abandoned, expired, polled, flagged);
            }
        });
    }

    public void sweepRefunds() {
        locks.runExclusively("reconciliation.refunds", LOCK_TTL, () -> {
            long deadline = System.nanoTime() + SWEEP_BUDGET.toNanos();
            Instant quietSince = clock.instant().minus(properties.getReconciliation().getPollAfter());
            int polled = drain(deadline, () -> refunds.findByStatusUpdatedBefore(RefundStatus.PENDING, quietSince,
                    page()), refundService::lookup);
            Instant stuckBefore = clock.instant().minus(properties.getReconciliation().getRefundStuckAfter());
            int flagged = 0;
            for (UUID refundId : refunds.findByStatusCreatedBefore(RefundStatus.PENDING, stuckBefore, page())) {
                if (safely(refundId, id -> refundService.flagIfStuck(id, properties.getReconciliation().getRefundStuckAfter()))) {
                    flagged++;
                }
            }
            if (polled + flagged > 0) {
                log.info("Refund sweep: {} pending refunds polled, {} stuck refunds flagged", polled, flagged);
            }
        });
    }

    /** Deletes relayed events and finished webhook deliveries older than {@code payflow.outbox.retention}. */
    public void pruneHistory() {
        locks.runExclusively("retention.events", LOCK_TTL, () -> {
            Instant before = clock.instant().minus(properties.getOutbox().getRetention());
            Integer deletedDeliveries = tx.execute(status -> deliveries.deleteFinishedBefore(before));
            Integer deletedEvents = tx.execute(status -> outboxEvents.deletePublishedBefore(before));
            if ((deletedDeliveries != null && deletedDeliveries > 0) || (deletedEvents != null && deletedEvents > 0)) {
                log.info("Retention: deleted {} events and {} webhook deliveries older than {}", deletedEvents,
                        deletedDeliveries, before);
            }
        });
    }

    int abandonInterruptedInitiations() {
        Duration gatewayBudget = properties.getGateway().getConnectTimeout().plus(properties.getGateway().getReadTimeout());
        Duration threshold = gatewayBudget.multipliedBy(3).compareTo(Duration.ofMinutes(5)) > 0
                ? gatewayBudget.multipliedBy(3) : Duration.ofMinutes(5);
        int count = 0;
        for (UUID attemptId : attempts.findByStatusSubmittedBefore(AttemptStatus.INITIATING,
                clock.instant().minus(threshold), page())) {
            PaymentAttempt attempt = attempts.findById(attemptId).orElse(null);
            if (attempt != null && safely(attemptId, id -> {
                updater.abandonInitiation(attempt.getPaymentId(), id);
                return true;
            })) {
                count++;
            }
        }
        return count;
    }

    int expireDuePayments(long deadline) {
        return drain(deadline, () -> payments.findExpired(EXPIRABLE, clock.instant(), page()), paymentId -> {
            // The customer may have paid at the last moment: ask the gateway before expiring.
            sync.syncPayment(paymentId);
            sync.expire(paymentId);
        });
    }

    int pollQuietAttempts(long deadline) {
        return drain(deadline, () -> attempts.findActiveNotUpdatedSince(POLLED,
                clock.instant().minus(properties.getReconciliation().getPollAfter()), page()), attemptId -> {
            PaymentAttempt attempt = attempts.findById(attemptId).orElse(null);
            if (attempt == null) {
                return;
            }
            if (!sync.syncAttempt(attempt.getPaymentId(), attemptId, "poll")) {
                updater.touchAttempt(attempt.getPaymentId(), attemptId);
            }
        });
    }

    int flagStaleAttempts() {
        Duration staleAfter = properties.getReconciliation().getStaleAfter();
        int count = 0;
        for (UUID attemptId : attempts.findByStatusSubmittedBefore(AttemptStatus.PROCESSING,
                clock.instant().minus(staleAfter), PageRequest.of(0, 500))) {
            PaymentAttempt attempt = attempts.findById(attemptId).orElse(null);
            if (attempt != null && safely(attemptId, id -> updater.flagStale(attempt.getPaymentId(), id, staleAfter))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Processes ids from {@code next} page by page until a page brings nothing new or the deadline passes.
     * Every processed item is touched (or leaves the queried state), so the next page moves on.
     */
    private int drain(long deadline, java.util.function.Supplier<List<UUID>> next, Consumer<UUID> action) {
        Set<UUID> seen = new HashSet<>();
        int processed = 0;
        while (System.nanoTime() < deadline) {
            List<UUID> ids = next.get();
            boolean progressed = false;
            for (UUID id : ids) {
                if (!seen.add(id)) {
                    continue;
                }
                progressed = true;
                safely(id, value -> {
                    action.accept(value);
                    return true;
                });
                processed++;
                if (System.nanoTime() >= deadline) {
                    break;
                }
            }
            if (!progressed || ids.size() < properties.getReconciliation().getBatchSize()) {
                break;
            }
        }
        return processed;
    }

    private boolean safely(UUID id, Function<UUID, Boolean> action) {
        try {
            return Boolean.TRUE.equals(action.apply(id));
        } catch (RuntimeException e) {
            log.warn("Reconciliation step failed for {}: {}", id, e.toString());
            return false;
        }
    }

    private PageRequest page() {
        return PageRequest.of(0, Math.max(1, properties.getReconciliation().getBatchSize()));
    }
}
