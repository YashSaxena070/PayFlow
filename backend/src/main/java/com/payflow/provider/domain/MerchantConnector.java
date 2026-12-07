package com.payflow.provider.domain;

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
 * A merchant's connection to one gateway: whether it is enabled, its routing priority and weight, and the
 * merchant's own credentials (AES-GCM encrypted). When no credentials are stored the platform credentials, if
 * any, are used.
 */
@Entity
@Table(name = "merchant_connectors")
public class MerchantConnector extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false)
    private int priority;

    @Column(nullable = false)
    private int weight;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ConnectorMode mode;

    @Column(name = "credentials_ciphertext", columnDefinition = "TEXT")
    private String credentialsCiphertext;

    @Column(name = "credentials_hint")
    private String credentialsHint;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MerchantConnector() {
    }

    public MerchantConnector(UUID merchantId, UUID providerId, boolean enabled, int priority, int weight,
                             ConnectorMode mode, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.providerId = providerId;
        this.enabled = enabled;
        this.priority = priority;
        this.weight = weight;
        this.mode = mode;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean hasOwnCredentials() {
        return credentialsCiphertext != null && !credentialsCiphertext.isBlank();
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getProviderId() { return providerId; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public int getWeight() { return weight; }
    public void setWeight(int weight) { this.weight = weight; }
    public ConnectorMode getMode() { return mode; }
    public void setMode(ConnectorMode mode) { this.mode = mode; }
    public String getCredentialsCiphertext() { return credentialsCiphertext; }
    public void setCredentialsCiphertext(String credentialsCiphertext) { this.credentialsCiphertext = credentialsCiphertext; }
    public String getCredentialsHint() { return credentialsHint; }
    public void setCredentialsHint(String credentialsHint) { this.credentialsHint = credentialsHint; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
