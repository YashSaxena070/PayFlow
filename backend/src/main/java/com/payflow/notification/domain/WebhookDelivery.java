package com.payflow.notification.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One event on its way to one endpoint, with the outcome of the latest attempt. */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "endpoint_id", nullable = false, updatable = false)
    private UUID endpointId;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 100, updatable = false)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_response_status")
    private Integer lastResponseStatus;

    @Column(name = "last_response_body", length = 1000)
    private String lastResponseBody;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "last_duration_ms")
    private Long lastDurationMs;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "claim_token")
    private UUID claimToken;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookDelivery() {
    }

    public WebhookDelivery(UUID endpointId, UUID merchantId, UUID eventId, String eventType, String payload,
                           Instant now) {
        this.id = UUID.randomUUID();
        this.endpointId = endpointId;
        this.merchantId = merchantId;
        this.eventId = eventId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = DeliveryStatus.PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    /** Reserves the delivery for one sender until {@code until}. */
    public void claim(UUID token, Instant until) {
        this.claimToken = token;
        this.lockedUntil = until;
    }

    public boolean isClaimedBy(UUID token) {
        return token != null && token.equals(claimToken);
    }

    public void succeeded(int httpStatus, String responseBody, long durationMs, Instant now) {
        recordAttempt(httpStatus, responseBody, null, durationMs, now);
        this.status = DeliveryStatus.SUCCEEDED;
        this.nextAttemptAt = null;
    }

    /** Records a failed attempt; a null {@code retryAt} means no more automatic retries. */
    public void failed(Integer httpStatus, String responseBody, String error, long durationMs, Instant retryAt,
                       Instant now) {
        recordAttempt(httpStatus, responseBody, error, durationMs, now);
        this.status = retryAt == null ? DeliveryStatus.FAILED : DeliveryStatus.PENDING;
        this.nextAttemptAt = retryAt;
    }

    /** Stops delivering without counting an attempt (the endpoint was disabled or removed). */
    public void abandoned(String reason) {
        this.status = DeliveryStatus.FAILED;
        this.lastError = truncate(reason, 500);
        this.nextAttemptAt = null;
        release();
    }

    public void retryNow(Instant now) {
        this.status = DeliveryStatus.PENDING;
        this.nextAttemptAt = now;
        release();
    }

    private void recordAttempt(Integer httpStatus, String responseBody, String error, long durationMs, Instant now) {
        this.attemptCount++;
        this.lastAttemptAt = now;
        this.lastResponseStatus = httpStatus;
        this.lastResponseBody = truncate(responseBody, 1000);
        this.lastError = truncate(error, 500);
        this.lastDurationMs = durationMs;
        release();
    }

    private void release() {
        this.lockedUntil = null;
        this.claimToken = null;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public UUID getId() { return id; }
    public UUID getEndpointId() { return endpointId; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public DeliveryStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getLastAttemptAt() { return lastAttemptAt; }
    public Integer getLastResponseStatus() { return lastResponseStatus; }
    public String getLastResponseBody() { return lastResponseBody; }
    public String getLastError() { return lastError; }
    public Long getLastDurationMs() { return lastDurationMs; }
    public Instant getCreatedAt() { return createdAt; }
}
