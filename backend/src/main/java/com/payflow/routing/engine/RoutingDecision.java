package com.payflow.routing.engine;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.routing.domain.RoutingStrategy;

import java.util.List;
import java.util.UUID;

/**
 * The ordered connectors to try for one payment, and why. The first step is tried first; the rest are
 * failovers used when a gateway cannot start the payment.
 */
public record RoutingDecision(
        RoutingStrategy strategy,
        UUID ruleId,
        String ruleName,
        String conditions,
        List<RouteStep> route,
        List<Exclusion> excluded,
        String summary,
        String requestedConnector
) {
    public RoutingDecision(RoutingStrategy strategy, UUID ruleId, String ruleName, String conditions,
                           List<RouteStep> route, List<Exclusion> excluded, String summary) {
        this(strategy, ruleId, ruleName, conditions, route, excluded, summary, null);
    }

    public record RouteStep(ResolvedConnector connector, String note) {
    }

    public record Exclusion(String connector, String reason) {
    }

    public boolean isEmpty() {
        return route.isEmpty();
    }

    public Explanation explanation() {
        return new Explanation(strategy, ruleId, ruleName, conditions, summary,
                route.stream().map(s -> new Explanation.Step(s.connector().code().code(), s.note())).toList(),
                excluded, requestedConnector);
    }

    /** JSON-friendly form stored with the payment and shown in the dashboard. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Explanation(
            RoutingStrategy strategy,
            UUID ruleId,
            String ruleName,
            String conditions,
            String summary,
            List<Step> route,
            List<Exclusion> excluded,
            String requestedConnector
    ) {
        public record Step(String connector, String note) {
        }
    }
}
