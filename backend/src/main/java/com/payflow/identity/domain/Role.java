package com.payflow.identity.domain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.payflow.identity.domain.Permissions.*;

/** Merchant team roles and the permissions each one grants. */
public enum Role {
    ADMIN("Admin", "Full access, including team, credentials and settings", Permissions.ALL),
    DEVELOPER("Developer", "API keys, webhooks and integration, read access to payments",
            List.of(PAYMENTS_READ, PAYMENTS_WRITE, REFUNDS_READ, CONNECTORS_READ, ROUTING_READ, RECONCILIATION_READ,
                    DEVELOPERS_MANAGE, EVENTS_READ, ANALYTICS_READ)),
    OPERATOR("Operator", "Day to day payment operations: payments, refunds and reconciliation",
            List.of(PAYMENTS_READ, PAYMENTS_WRITE, REFUNDS_READ, REFUNDS_WRITE, RECONCILIATION_READ,
                    RECONCILIATION_MANAGE, CONNECTORS_READ, ROUTING_READ, EVENTS_READ, ANALYTICS_READ)),
    ANALYST("Analyst", "Read-only access to payments, analytics and audit history",
            List.of(PAYMENTS_READ, REFUNDS_READ, CONNECTORS_READ, ROUTING_READ, RECONCILIATION_READ, EVENTS_READ,
                    AUDIT_READ, ANALYTICS_READ));

    private final String label;
    private final String description;
    private final Set<String> permissions;

    Role(String label, String description, List<String> permissions) {
        this.label = label;
        this.description = description;
        this.permissions = Set.copyOf(new LinkedHashSet<>(permissions));
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public Set<String> permissions() {
        return permissions;
    }
}
