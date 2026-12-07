package com.payflow.outbox.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * An event written in the same transaction as the state change it describes (transactional outbox). The relay
 * publishes it to Kafka (when enabled) and fans it out to the merchant's webhook endpoints.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "aggregate_type", nullable = false, length = 50)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "publish_attempts", nullable = false)
    private int publishAttempts;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "claim_token")
    private UUID claimToken;

    protected OutboxEvent() {
    }

    public OutboxEvent(UUID id, UUID merchantId, String aggregateType, UUID aggregateId, String eventType, String payload,
                       Instant occurredAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.nextAttemptAt = occurredAt;
    }

    public void markPublished(Instant now) {
        this.publishedAt = now;
        this.publishAttempts++;
        this.lastError = null;
        this.lockedUntil = null;
        this.claimToken = null;
    }

    public void markFailed(String error, Instant retryAt) {
        this.publishAttempts++;
        this.lastError = error == null ? null : error.length() > 500 ? error.substring(0, 500) : error;
        this.nextAttemptAt = retryAt;
        this.lockedUntil = null;
        this.claimToken = null;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public String getAggregateType() { return aggregateType; }
    public UUID getAggregateId() { return aggregateId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public Instant getOccurredAt() { return occurredAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getPublishAttempts() { return publishAttempts; }
    public String getLastError() { return lastError; }
}
