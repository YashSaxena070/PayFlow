package com.payflow.refund.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * A refund of one payment attempt. Normally the attempt is the payment's succeeded attempt; a refund of any
 * other attempt reverses a duplicate capture and does not reduce the payment's refundable amount.
 */
@Entity
@Table(name = "refunds")
public class Refund extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "attempt_id", updatable = false)
    private UUID attemptId;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private RefundStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 255, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64, updatable = false)
    private String requestHash;

    @Column(name = "provider_refund_reference")
    private String providerRefundReference;

    @Column(name = "provider_code", length = 50)
    private String providerCode;

    @Column(length = 255)
    private String reason;

    @Column(name = "failure_code", length = 100)
    private String failureCode;

    @Column(name = "failure_message", length = 500)
    private String failureMessage;

    @Column(name = "created_by", length = 255, updatable = false)
    private String createdBy;

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Refund() {
    }

    public Refund(UUID paymentId, UUID merchantId, UUID attemptId, long amountMinor, String currency,
                  String idempotencyKey, String requestHash, String providerCode, String reason, String createdBy,
                  Instant now) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.merchantId = merchantId;
        this.attemptId = attemptId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.providerCode = providerCode;
        this.reason = reason;
        this.createdBy = createdBy;
        this.status = RefundStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void submitted(String providerReference, Instant now) {
        if (providerReference != null) {
            this.providerRefundReference = providerReference;
        }
        this.updatedAt = now;
    }

    public void succeeded(String providerReference, Instant now) {
        submitted(providerReference, now);
        this.status = RefundStatus.SUCCEEDED;
        this.failureCode = null;
        this.failureMessage = null;
        this.completedAt = now;
    }

    public void failed(String code, String message, Instant now) {
        this.status = RefundStatus.FAILED;
        this.failureCode = code == null || code.length() <= 100 ? code : code.substring(0, 100);
        this.failureMessage = message == null || message.length() <= 500 ? message : message.substring(0, 500);
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getAttemptId() { return attemptId; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public RefundStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getProviderRefundReference() { return providerRefundReference; }
    public String getProviderCode() { return providerCode; }
    public String getReason() { return reason; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getCompletedAt() { return completedAt; }
}
