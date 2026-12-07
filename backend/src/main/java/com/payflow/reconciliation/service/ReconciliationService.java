package com.payflow.reconciliation.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.web.Pages;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.service.PaymentSyncService;
import com.payflow.payment.service.PaymentUpdater;
import com.payflow.provider.spi.GatewayRefundStatus;
import com.payflow.provider.spi.RefundResult;
import com.payflow.reconciliation.domain.CaseResolution;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.domain.ReconciliationCase;
import com.payflow.reconciliation.dto.CaseResponse;
import com.payflow.reconciliation.dto.ReconciliationRunResponse;
import com.payflow.reconciliation.dto.ReconciliationSummary;
import com.payflow.reconciliation.dto.ResolveCaseRequest;
import com.payflow.reconciliation.repository.ReconciliationCaseRepository;
import com.payflow.refund.domain.Refund;
import com.payflow.refund.domain.RefundStatus;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.refund.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Operator view of reconciliation: list and resolve cases, and re-check a merchant's open payments on demand. */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final int RUN_LIMIT = 200;

    private final ReconciliationCaseRepository cases;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentUpdater updater;
    private final PaymentSyncService sync;
    private final RefundService refundService;
    private final OutboxService outbox;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ReconciliationService(ReconciliationCaseRepository cases, PaymentRepository payments,
                                 RefundRepository refunds, PaymentUpdater updater, PaymentSyncService sync,
                                 RefundService refundService, OutboxService outbox, AuditService audit,
                                 PlatformTransactionManager transactionManager, Clock clock) {
        this.cases = cases;
        this.payments = payments;
        this.refunds = refunds;
        this.updater = updater;
        this.sync = sync;
        this.refundService = refundService;
        this.outbox = outbox;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<CaseResponse> list(UUID merchantId, String status, CaseType type, UUID paymentId,
                                           Integer page, Integer size) {
        String normalized = status == null || status.isBlank() ? null : status.strip().toUpperCase();
        if (normalized != null && !normalized.equals(ReconciliationCase.OPEN)
                && !normalized.equals(ReconciliationCase.RESOLVED)) {
            throw PayflowException.validation("status must be OPEN or RESOLVED");
        }
        return PageResponse.of(cases.search(merchantId, normalized, type, paymentId, Pages.newestFirst(page, size)),
                CaseResponse::from);
    }

    @Transactional(readOnly = true)
    public CaseResponse get(UUID merchantId, UUID id) {
        return CaseResponse.from(find(merchantId, id));
    }

    @Transactional(readOnly = true)
    public ReconciliationSummary summary(UUID merchantId) {
        Map<CaseType, Long> counts = new EnumMap<>(CaseType.class);
        for (Object[] row : cases.countByType(merchantId, ReconciliationCase.OPEN)) {
            counts.put((CaseType) row[0], ((Number) row[1]).longValue());
        }
        List<ReconciliationSummary.TypeCount> byType = new ArrayList<>();
        long total = 0;
        for (CaseType type : CaseType.values()) {
            long count = counts.getOrDefault(type, 0L);
            total += count;
            byType.add(new ReconciliationSummary.TypeCount(type.name(), type.label(), count,
                    type.resolutions().stream().map(Enum::name).toList()));
        }
        return new ReconciliationSummary(total, byType);
    }

    /**
     * Applies an operator's decision. For payment cases the payment is moved to the confirmed state (and any gateway
     * calls that requires run after commit); for a stuck refund the refund is settled as confirmed.
     */
    public CaseResponse resolve(UUID merchantId, UUID caseId, ResolveCaseRequest request) {
        ReconciliationCase existing = find(merchantId, caseId);
        CaseResolution resolution = request.resolution();
        if (!existing.getCaseType().resolutions().contains(resolution)) {
            throw PayflowException.validation("A " + existing.getCaseType().label().toLowerCase()
                    + " case can be resolved with: " + existing.getCaseType().resolutions());
        }
        String actor = CurrentPrincipal.get().actorLabel();
        String reason = request.reason() == null || request.reason().isBlank() ? defaultReason(resolution)
                : request.reason().strip();

        PaymentUpdater.FollowUps followUps = tx.execute(status -> {
            Payment payment = payments.lockById(existing.getPaymentId()).orElseThrow();
            ReconciliationCase c = cases.findById(caseId).orElseThrow();
            if (!c.isOpen()) {
                throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, HttpStatus.CONFLICT,
                        "This case was already resolved.");
            }
            Instant now = clock.instant();
            PaymentUpdater.FollowUps result = PaymentUpdater.FollowUps.none(payment.getId());
            if (c.getCaseType() == CaseType.REFUND_STUCK) {
                // Close the case first so the refund settling below does not auto-resolve it.
                c.resolve(resolution, reason, actor, now);
                if (resolution == CaseResolution.MARK_SUCCEEDED) {
                    refundService.applyGatewayResult(c.getRefundId(),
                            new RefundResult(GatewayRefundStatus.SUCCEEDED, null, null, null, "manual"), "manual");
                } else if (resolution == CaseResolution.MARK_FAILED) {
                    refundService.applyGatewayResult(c.getRefundId(), new RefundResult(GatewayRefundStatus.FAILED,
                            null, "resolved_manually", reason, "manual"), "manual");
                }
            } else {
                if (resolution == CaseResolution.MARK_SUCCEEDED) {
                    result = updater.resolveManually(payment.getId(), c.getAttemptId(), PaymentStatus.SUCCEEDED, reason);
                } else if (resolution == CaseResolution.MARK_FAILED) {
                    result = updater.resolveManually(payment.getId(), c.getAttemptId(), PaymentStatus.FAILED, reason);
                }
                c.resolve(resolution, reason, actor, now);
            }
            outbox.record(merchantId, "reconciliation_case", c.getId(), EventTypes.RECONCILIATION_CASE_RESOLVED,
                    CaseResponse.from(c));
            audit.record(merchantId, "reconciliation_case.resolved", "reconciliation_case", c.getId(),
                    Map.of("type", c.getCaseType().name(), "resolution", resolution.name(), "reason", reason,
                            "paymentId", c.getPaymentId().toString()));
            return result;
        });
        sync.run(followUps, 0);
        return CaseResponse.from(cases.findById(caseId).orElseThrow());
    }

    /** Re-checks this merchant's open payments and pending refunds with their gateways now. */
    public ReconciliationRunResponse runNow(UUID merchantId) {
        List<UUID> open = payments.findIdsByMerchantAndStatuses(merchantId,
                List.of(PaymentStatus.CREATED, PaymentStatus.REQUIRES_ACTION, PaymentStatus.PROCESSING),
                PageRequest.of(0, RUN_LIMIT));
        int paymentsChanged = 0;
        for (UUID paymentId : open) {
            try {
                PaymentStatus before = payments.findById(paymentId).map(Payment::getStatus).orElse(null);
                sync.syncPayment(paymentId);
                PaymentStatus after = payments.findById(paymentId).map(Payment::getStatus).orElse(null);
                if (before != after) {
                    paymentsChanged++;
                }
            } catch (RuntimeException e) {
                log.warn("Reconciliation run could not sync payment {}: {}", paymentId, e.toString());
            }
        }
        List<UUID> pending = refunds.findIdsByMerchantAndStatus(merchantId, RefundStatus.PENDING,
                PageRequest.of(0, RUN_LIMIT));
        int refundsChanged = 0;
        for (UUID refundId : pending) {
            try {
                refundService.lookup(refundId);
                if (refunds.findById(refundId).map(Refund::getStatus).orElse(RefundStatus.PENDING) != RefundStatus.PENDING) {
                    refundsChanged++;
                }
            } catch (RuntimeException e) {
                log.warn("Reconciliation run could not look up refund {}: {}", refundId, e.toString());
            }
        }
        audit.record(merchantId, "reconciliation.run", "merchant", merchantId,
                Map.of("payments", open.size(), "refunds", pending.size()));
        return new ReconciliationRunResponse(open.size(), pending.size(), paymentsChanged, refundsChanged,
                cases.countByMerchantIdAndCaseStatus(merchantId, ReconciliationCase.OPEN));
    }

    private ReconciliationCase find(UUID merchantId, UUID id) {
        return cases.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Reconciliation case"));
    }

    private static String defaultReason(CaseResolution resolution) {
        return switch (resolution) {
            case MARK_SUCCEEDED -> "Confirmed as paid in the gateway dashboard.";
            case MARK_FAILED -> "Confirmed in the gateway dashboard that no money moved.";
            case DISMISS -> "Reviewed; no change needed.";
            case AUTO_RESOLVED -> "Resolved automatically.";
        };
    }
}
