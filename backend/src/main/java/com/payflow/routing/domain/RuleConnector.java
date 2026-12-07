package com.payflow.routing.domain;

/** A connector named by a routing rule. {@code weight} only matters for the WEIGHTED strategy. */
public record RuleConnector(String connector, Integer weight) {

    public int weightOrDefault() {
        return weight == null ? 100 : weight;
    }
}
