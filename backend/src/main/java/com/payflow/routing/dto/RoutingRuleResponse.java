package com.payflow.routing.dto;

import com.payflow.routing.domain.RoutingConditions;
import com.payflow.routing.domain.RoutingRule;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleConnector;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RoutingRuleResponse(
        UUID id,
        String name,
        String description,
        RoutingStrategy strategy,
        String strategyLabel,
        int priority,
        boolean enabled,
        RoutingConditions conditions,
        String conditionsSummary,
        List<RuleConnector> connectors,
        Integer version,
        Instant createdAt,
        Instant updatedAt
) {
    public static RoutingRuleResponse from(RoutingRule rule) {
        RoutingConditions conditions = rule.conditions();
        return new RoutingRuleResponse(rule.getId(), rule.getName(), rule.getDescription(), rule.getStrategy(),
                rule.getStrategy().label(), rule.getPriority(), rule.isEnabled(), conditions, conditions.describe(),
                rule.connectors(), rule.getVersion(), rule.getCreatedAt(), rule.getUpdatedAt());
    }
}
