package com.payflow.routing.domain;

import java.util.List;
import java.util.UUID;

/** A parsed, enabled routing rule as the engine sees it. */
public record RuleDefinition(
        UUID id,
        String name,
        int priority,
        RoutingStrategy strategy,
        RoutingConditions conditions,
        List<RuleConnector> connectors
) {
}
