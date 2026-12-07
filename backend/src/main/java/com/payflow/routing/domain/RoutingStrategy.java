package com.payflow.routing.domain;

public enum RoutingStrategy {
    PRIORITY("Priority", "Try connectors in order; fail over to the next one when a gateway errors."),
    WEIGHTED("Weighted split", "Split traffic between connectors by weight; the others remain fallbacks."),
    SUCCESS_RATE("Success rate", "Send each payment to the connector with the best recent success rate, "
            + "exploring the others a small share of the time.");

    private final String label;
    private final String description;

    RoutingStrategy(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }
}
