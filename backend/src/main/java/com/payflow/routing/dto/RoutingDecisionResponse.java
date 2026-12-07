package com.payflow.routing.dto;

import com.payflow.provider.service.GatewayRegistry;
import com.payflow.routing.engine.RoutingDecision;

import java.util.List;
import java.util.UUID;

public record RoutingDecisionResponse(
        String strategy,
        String strategyLabel,
        UUID ruleId,
        String ruleName,
        String conditions,
        String summary,
        List<Step> route,
        List<RoutingDecision.Exclusion> excluded
) {
    public record Step(String connector, String displayName, String mode, String credentialSource, String note) {
    }

    public static RoutingDecisionResponse from(RoutingDecision decision, GatewayRegistry registry) {
        List<Step> steps = decision.route().stream()
                .map(s -> new Step(s.connector().code().code(), registry.get(s.connector().code()).descriptor().displayName(),
                        s.connector().mode().name(), s.connector().source().name(), s.note()))
                .toList();
        return new RoutingDecisionResponse(decision.strategy().name(), decision.strategy().label(), decision.ruleId(),
                decision.ruleName(), decision.conditions(), decision.summary(), steps, decision.excluded());
    }
}
