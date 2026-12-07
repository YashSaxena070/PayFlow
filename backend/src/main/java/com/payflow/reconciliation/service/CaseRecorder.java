package com.payflow.reconciliation.service;

import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import com.payflow.reconciliation.domain.CaseResolution;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.domain.ReconciliationCase;
import com.payflow.reconciliation.dto.CaseResponse;
import com.payflow.reconciliation.repository.ReconciliationCaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Opens and auto-resolves reconciliation cases inside the caller's transaction. */
@Service
public class CaseRecorder {

    private static final Logger log = LoggerFactory.getLogger(CaseRecorder.class);

    private final ReconciliationCaseRepository repository;
    private final OutboxService outbox;
    private final Clock clock;

    public CaseRecorder(ReconciliationCaseRepository repository, OutboxService outbox, Clock clock) {
        this.repository = repository;
        this.outbox = outbox;
        this.clock = clock;
    }

    /** Opens a case unless an open case of the same type already exists for the attempt or refund. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void open(UUID merchantId, UUID paymentId, UUID attemptId, UUID refundId, CaseType type,
                     String expectedStatus, String providerStatus, String details) {
        List<ReconciliationCase> existing = refundId != null
                ? repository.findByRefundIdAndCaseTypeAndCaseStatus(refundId, type, ReconciliationCase.OPEN)
                : attemptId != null
                ? repository.findByAttemptIdAndCaseTypeAndCaseStatus(attemptId, type, ReconciliationCase.OPEN)
                : List.of();
        if (!existing.isEmpty()) {
            return;
        }
        ReconciliationCase c = repository.save(new ReconciliationCase(merchantId, paymentId, attemptId, refundId, type,
                expectedStatus, providerStatus, details, clock.instant()));
        log.warn("Reconciliation case {} opened: {} for payment {}", c.getId(), type, paymentId);
        outbox.record(merchantId, "reconciliation_case", c.getId(), EventTypes.RECONCILIATION_CASE_OPENED,
                CaseResponse.from(c));
    }

    /**
     * Opens a case only if no case of this type was ever recorded for the attempt or refund, so a case an operator
     * dismissed is not reopened by the next reconciliation run.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean openOnce(UUID merchantId, UUID paymentId, UUID attemptId, UUID refundId, CaseType type,
                            String expectedStatus, String providerStatus, String details) {
        boolean recorded = refundId != null ? repository.existsByRefundIdAndCaseType(refundId, type)
                : attemptId != null && repository.existsByAttemptIdAndCaseType(attemptId, type);
        if (recorded) {
            return false;
        }
        open(merchantId, paymentId, attemptId, refundId, type, expectedStatus, providerStatus, details);
        return true;
    }

    /** Closes open cases of a type for an attempt whose underlying problem cleared on its own. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void autoResolveForAttempt(UUID attemptId, CaseType type, String reason) {
        for (ReconciliationCase c : repository.findByAttemptIdAndCaseTypeAndCaseStatus(attemptId, type,
                ReconciliationCase.OPEN)) {
            c.resolve(CaseResolution.AUTO_RESOLVED, reason, "system", clock.instant());
            outbox.record(c.getMerchantId(), "reconciliation_case", c.getId(), EventTypes.RECONCILIATION_CASE_RESOLVED,
                    CaseResponse.from(c));
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void autoResolveForRefund(UUID refundId, CaseType type, String reason) {
        for (ReconciliationCase c : repository.findByRefundIdAndCaseTypeAndCaseStatus(refundId, type,
                ReconciliationCase.OPEN)) {
            c.resolve(CaseResolution.AUTO_RESOLVED, reason, "system", clock.instant());
            outbox.record(c.getMerchantId(), "reconciliation_case", c.getId(), EventTypes.RECONCILIATION_CASE_RESOLVED,
                    CaseResponse.from(c));
        }
    }
}
