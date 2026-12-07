package com.payflow.routing.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.payflow.common.json.Json;
import com.payflow.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A merchant's routing rule. Rules are evaluated by ascending priority; the first matching rule decides. */
@Entity
@Table(name = "routing_rules")
public class RoutingRule extends AssignedIdEntity {

    private static final TypeReference<List<RuleConnector>> CONNECTOR_LIST = new TypeReference<>() {
    };

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private RoutingStrategy strategy;

    @Column(name = "conditions_json", nullable = false, columnDefinition = "TEXT")
    private String conditionsJson;

    @Column(name = "connectors_json", nullable = false, columnDefinition = "TEXT")
    private String connectorsJson;

    @Column(nullable = false)
    private int priority;

    @Column(nullable = false)
    private boolean enabled;

    @Version
    private Integer version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RoutingRule() {
    }

    public RoutingRule(UUID merchantId, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, String description, RoutingStrategy strategy, int priority, boolean enabled,
                       RoutingConditions conditions, List<RuleConnector> connectors, Instant now) {
        this.name = name;
        this.description = description;
        this.strategy = strategy;
        this.priority = priority;
        this.enabled = enabled;
        this.conditionsJson = Json.write(conditions);
        this.connectorsJson = Json.write(connectors);
        this.updatedAt = now;
    }

    public RoutingConditions conditions() {
        if (conditionsJson == null || conditionsJson.isBlank()) {
            return RoutingConditions.ANY;
        }
        RoutingConditions parsed = Json.read(conditionsJson, RoutingConditions.class);
        return parsed == null ? RoutingConditions.ANY : parsed;
    }

    public List<RuleConnector> connectors() {
        if (connectorsJson == null || connectorsJson.isBlank()) {
            return List.of();
        }
        List<RuleConnector> parsed = Json.read(connectorsJson, CONNECTOR_LIST);
        return parsed == null ? List.of() : parsed;
    }

    public RuleDefinition definition() {
        return new RuleDefinition(id, name, priority, strategy, conditions(), connectors());
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public RoutingStrategy getStrategy() { return strategy; }
    public int getPriority() { return priority; }
    public boolean isEnabled() { return enabled; }
    public Integer getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
