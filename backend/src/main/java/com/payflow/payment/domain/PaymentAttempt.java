package com.payflow.payment.domain;

import com.payflow.common.json.Json;
import com.payflow.common.persistence.AssignedIdEntity;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.NextAction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** One try at one gateway. A payment has one or more attempts, numbered from 1. */
@Entity
@Table(name = "payment_attempts")
public class PaymentAttempt extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private UUID providerId;

    @Column(name = "connector_id")
    private UUID connectorId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Column(name = "provider_reference")
    private String providerReference;

    @Column(name = "provider_transaction_id")
    private String providerTransactionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private AttemptStatus status;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "payment_method", length = 50)
    private String paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private ConnectorMode mode;

    @Enumerated(EnumType.STRING)
    @Column(name = "credential_source", length = 10)
    private CredentialSource credentialSource;

    @Column(name = "next_action_json", columnDefinition = "TEXT")
    private String nextActionJson;

    @Column(name = "raw_status", length = 100)
    private String rawStatus;

    @Column(name = "failure_code", length = 100)
    private String failureCode;

    @Column(name = "failure_message_safe", length = 500)
    private String failureMessage;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected PaymentAttempt() {
    }

    public PaymentAttempt(UUID paymentId, UUID providerId, UUID connectorId, int attemptNumber, long amountMinor,
                          String paymentMethod, ConnectorMode mode, CredentialSource credentialSource, Instant now) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.providerId = providerId;
        this.connectorId = connectorId;
        this.attemptNumber = attemptNumber;
        this.amountMinor = amountMinor;
        this.paymentMethod = paymentMethod;
        this.mode = mode;
        this.credentialSource = credentialSource;
        this.status = AttemptStatus.INITIATING;
        this.submittedAt = now;
        this.updatedAt = now;
    }

    public void started(String providerReference, NextAction nextAction, String rawStatus, long latencyMs, Instant now) {
        this.providerReference = providerReference;
        this.nextActionJson = nextAction == null ? null : Json.write(nextAction);
        this.rawStatus = clip(rawStatus, 100);
        this.latencyMs = latencyMs;
        this.status = AttemptStatus.REQUIRES_ACTION;
        this.updatedAt = now;
    }

    public void errored(String code, String message, long latencyMs, Instant now) {
        this.status = AttemptStatus.ERROR;
        this.failureCode = clip(code, 100);
        this.failureMessage = clip(message, 500);
        this.latencyMs = latencyMs;
        this.completedAt = now;
        this.updatedAt = now;
    }

    /** A declined try inside a gateway session that stays open for another try. */
    public void declined(String code, String message, String rawStatus, Instant now) {
        this.failureCode = clip(code, 100);
        this.failureMessage = clip(message, 500);
        this.rawStatus = clip(rawStatus, 100);
        this.updatedAt = now;
    }

    public void processing(String rawStatus, String transactionId, Instant now) {
        this.status = AttemptStatus.PROCESSING;
        this.rawStatus = clip(rawStatus, 100);
        if (transactionId != null) {
            this.providerTransactionId = transactionId;
        }
        this.updatedAt = now;
    }

    public void succeeded(String transactionId, String method, String rawStatus, Instant now) {
        this.status = AttemptStatus.SUCCEEDED;
        if (transactionId != null) {
            this.providerTransactionId = transactionId;
        }
        if (method != null) {
            this.paymentMethod = method;
        }
        this.rawStatus = clip(rawStatus, 100);
        this.failureCode = null;
        this.failureMessage = null;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void finished(AttemptStatus finalStatus, String code, String message, String rawStatus, Instant now) {
        this.status = finalStatus;
        if (code != null) {
            this.failureCode = clip(code, 100);
        }
        if (message != null) {
            this.failureMessage = clip(message, 500);
        }
        if (rawStatus != null) {
            this.rawStatus = clip(rawStatus, 100);
        }
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void recordTransaction(String transactionId, Instant now) {
        if (transactionId != null && !transactionId.equals(providerTransactionId)) {
            this.providerTransactionId = transactionId;
            this.updatedAt = now;
        }
    }

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public NextAction nextAction() {
        return nextActionJson == null ? null : Json.read(nextActionJson, NextAction.class);
    }

    private static String clip(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getProviderId() { return providerId; }
    public UUID getConnectorId() { return connectorId; }
    public int getAttemptNumber() { return attemptNumber; }
    public String getProviderReference() { return providerReference; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public AttemptStatus getStatus() { return status; }
    public long getAmountMinor() { return amountMinor; }
    public String getPaymentMethod() { return paymentMethod; }
    public ConnectorMode getMode() { return mode; }
    public CredentialSource getCredentialSource() { return credentialSource; }
    public String getRawStatus() { return rawStatus; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public Long getLatencyMs() { return latencyMs; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
