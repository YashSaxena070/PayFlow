package com.payflow.routing.dto;

import com.payflow.routing.domain.RoutingConditions;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleConnector;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A routing rule. {@code connectors} lists the connectors the rule may use, in order; leave it empty to use every
 * connector that can take the payment. {@code version} enables optimistic locking on update.
 */
public record RoutingRuleRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 500) String description,
        @NotNull RoutingStrategy strategy,
        @Min(1) @Max(1000) Integer priority,
        Boolean enabled,
        RoutingConditions conditions,
        @Size(max = 5) List<RuleConnector> connectors,
        Integer version
) {
}
