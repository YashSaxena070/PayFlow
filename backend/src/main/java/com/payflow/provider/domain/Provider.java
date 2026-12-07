package com.payflow.provider.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A gateway known to the platform. Rows are seeded by migrations; one per {@link GatewayCode}. */
@Entity
@Table(name = "providers")
public class Provider {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "adapter_type", nullable = false, length = 50)
    private String adapterType;

    @Column(name = "capabilities_json", nullable = false, columnDefinition = "TEXT")
    private String capabilitiesJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Provider() {
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getDisplayName() { return displayName; }
    public boolean isEnabled() { return enabled; }
    public String getAdapterType() { return adapterType; }
    public String getCapabilitiesJson() { return capabilitiesJson; }
    public Instant getCreatedAt() { return createdAt; }
}
