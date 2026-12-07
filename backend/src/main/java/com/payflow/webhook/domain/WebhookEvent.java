package com.payflow.webhook.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A verified notification received from a gateway, stored before it is processed (deduplicated per gateway). */
@Entity
@Table(name = "webhook_events")
public class WebhookEvent extends AssignedIdEntity {

    public static final String RECEIVED = "RECEIVED";
    public static final String PROCESSED = "PROCESSED";
    public static final String IGNORED = "IGNORED";
    public static final String FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private UUID providerId;

    @Column(name = "provider_event_id", nullable = false, updatable = false)
    private String providerEventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid;

    @Column(name = "payload_redacted", nullable = false, columnDefinition = "TEXT")
    private String payloadRedacted;

    @Column(name = "normalized_json", columnDefinition = "TEXT")
    private String normalizedJson;

    @Column(name = "processing_status", nullable = false, length = 50)
    private String processingStatus;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "connector_id")
    private UUID connectorId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "attempt_id")
    private UUID attemptId;

    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected WebhookEvent() {
    }

    public WebhookEvent(UUID providerId, String providerEventId, String eventType, String payloadRedacted,
                        String normalizedJson, UUID merchantId, UUID connectorId, Instant now) {
        this.id = UUID.randomUUID();
        this.providerId = providerId;
        this.providerEventId = providerEventId.length() <= 255 ? providerEventId : providerEventId.substring(0, 255);
        this.eventType = eventType == null ? "unknown" : eventType.length() <= 100 ? eventType : eventType.substring(0, 100);
        this.signatureValid = true;
        this.payloadRedacted = payloadRedacted;
        this.normalizedJson = normalizedJson;
        this.merchantId = merchantId;
        this.connectorId = connectorId;
        this.processingStatus = RECEIVED;
        this.receivedAt = now;
    }

    public void finish(String status, String error, UUID merchantId, UUID paymentId, UUID attemptId, UUID refundId,
                       Instant now) {
        this.processingStatus = status;
        this.errorMessage = error == null || error.length() <= 500 ? error : error.substring(0, 500);
        if (merchantId != null) this.merchantId = merchantId;
        if (paymentId != null) this.paymentId = paymentId;
        if (attemptId != null) this.attemptId = attemptId;
        if (refundId != null) this.refundId = refundId;
        this.processedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getProviderId() { return providerId; }
    public String getProviderEventId() { return providerEventId; }
    public String getEventType() { return eventType; }
    public String getPayloadRedacted() { return payloadRedacted; }
    public String getNormalizedJson() { return normalizedJson; }
    public String getProcessingStatus() { return processingStatus; }
    public String getErrorMessage() { return errorMessage; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getConnectorId() { return connectorId; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getRefundId() { return refundId; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getProcessedAt() { return processedAt; }
}
