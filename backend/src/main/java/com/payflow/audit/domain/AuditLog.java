package com.payflow.audit.domain;

import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
public class AuditLog extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "actor_type", length = 20)
    private String actorType;

    @Column(name = "actor_label")
    private String actorLabel;

    @Column(nullable = false, length = 100)
    private String action;

    @Column(name = "resource_type", nullable = false, length = 50)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, length = 100)
    private String resourceId;

    @Column(name = "metadata_redacted", columnDefinition = "TEXT")
    private String metadataRedacted;

    @Column(name = "correlation_id", nullable = false, length = 100)
    private String correlationId;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    public AuditLog(UUID merchantId, UUID actorId, String actorType, String actorLabel, String action,
                    String resourceType, String resourceId, String metadataRedacted, String correlationId,
                    String ipAddress, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.actorId = actorId;
        this.actorType = actorType;
        this.actorLabel = actorLabel;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.metadataRedacted = metadataRedacted;
        this.correlationId = correlationId;
        this.ipAddress = ipAddress;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getActorId() { return actorId; }
    public String getActorType() { return actorType; }
    public String getActorLabel() { return actorLabel; }
    public String getAction() { return action; }
    public String getResourceType() { return resourceType; }
    public String getResourceId() { return resourceId; }
    public String getMetadataRedacted() { return metadataRedacted; }
    public String getCorrelationId() { return correlationId; }
    public String getIpAddress() { return ipAddress; }
    public Instant getCreatedAt() { return createdAt; }
}
