package com.payflow.notification.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A merchant URL that receives signed event notifications. */
@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint extends AssignedIdEntity {

    /** Subscribes to every event type, including types added later. */
    public static final String ALL_EVENTS = "*";

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(nullable = false, length = 1000)
    private String url;

    @Column(length = 255)
    private String description;

    @Column(name = "secret_ciphertext", nullable = false, columnDefinition = "TEXT")
    private String secretCiphertext;

    @Column(name = "enabled_events", nullable = false, length = 2000)
    private String enabledEvents;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookEndpoint() {
    }

    public WebhookEndpoint(UUID id, UUID merchantId, String url, String description, List<String> events,
                           boolean enabled, String secretCiphertext, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.url = url;
        this.description = description;
        this.enabledEvents = String.join(",", events);
        this.enabled = enabled;
        this.secretCiphertext = secretCiphertext;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public List<String> events() {
        return Arrays.stream(enabledEvents.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    public boolean subscribesTo(String eventType) {
        List<String> events = events();
        return events.contains(ALL_EVENTS) || events.contains(eventType);
    }

    public void update(String url, String description, List<String> events, Boolean enabled, Instant now) {
        if (url != null) {
            this.url = url;
        }
        if (description != null) {
            this.description = description.isBlank() ? null : description.strip();
        }
        if (events != null) {
            this.enabledEvents = String.join(",", events);
        }
        if (enabled != null) {
            this.enabled = enabled;
        }
        this.updatedAt = now;
    }

    public void rotateSecret(String ciphertext, Instant now) {
        this.secretCiphertext = ciphertext;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public String getUrl() { return url; }
    public String getDescription() { return description; }
    public String getSecretCiphertext() { return secretCiphertext; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
