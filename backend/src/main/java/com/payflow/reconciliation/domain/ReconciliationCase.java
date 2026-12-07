package com.payflow.reconciliation.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Something FluxPay could not settle automatically and an operator should look at. */
@Entity
@Table(name = "reconciliation_cases")
public class ReconciliationCase extends AssignedIdEntity {

    public static final String OPEN = "OPEN";
    public static final String RESOLVED = "RESOLVED";

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "attempt_id", updatable = false)
    private UUID attemptId;

    @Column(name = "refund_id", updatable = false)
    private UUID refundId;

    @Enumerated(EnumType.STRING)
    @Column(name = "case_type", nullable = false, length = 50, updatable = false)
    private CaseType caseType;

    @Column(name = "expected_status", nullable = false, length = 50)
    private String expectedStatus;

    @Column(name = "provider_status", length = 50)
    private String providerStatus;

    @Column(name = "case_status", nullable = false, length = 50)
    private String caseStatus;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private CaseResolution resolution;

    @Column(name = "resolution_reason", length = 500)
    private String resolutionReason;

    @Column(columnDefinition = "TEXT")
    private String details;

    @Column(name = "resolved_by", length = 255)
    private String resolvedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected ReconciliationCase() {
    }

    public ReconciliationCase(UUID merchantId, UUID paymentId, UUID attemptId, UUID refundId, CaseType caseType,
                              String expectedStatus, String providerStatus, String details, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.paymentId = paymentId;
        this.attemptId = attemptId;
        this.refundId = refundId;
        this.caseType = caseType;
        this.expectedStatus = expectedStatus;
        this.providerStatus = providerStatus == null || providerStatus.length() <= 50 ? providerStatus
                : providerStatus.substring(0, 50);
        this.details = details;
        this.caseStatus = OPEN;
        this.createdAt = now;
    }

    public void resolve(CaseResolution resolution, String reason, String resolvedBy, Instant now) {
        this.caseStatus = RESOLVED;
        this.resolution = resolution;
        this.resolutionReason = reason == null || reason.length() <= 500 ? reason : reason.substring(0, 500);
        this.resolvedBy = resolvedBy;
        this.resolvedAt = now;
    }

    public boolean isOpen() {
        return OPEN.equals(caseStatus);
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getRefundId() { return refundId; }
    public CaseType getCaseType() { return caseType; }
    public String getExpectedStatus() { return expectedStatus; }
    public String getProviderStatus() { return providerStatus; }
    public String getCaseStatus() { return caseStatus; }
    public CaseResolution getResolution() { return resolution; }
    public String getResolutionReason() { return resolutionReason; }
    public String getDetails() { return details; }
    public String getResolvedBy() { return resolvedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
