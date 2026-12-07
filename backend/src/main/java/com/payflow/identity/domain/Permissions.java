package com.payflow.identity.domain;

import java.util.List;
import java.util.Set;

/** Permission names, used as Spring Security authorities and as API key scopes. */
public final class Permissions {

    public static final String PAYMENTS_READ = "payments:read";
    public static final String PAYMENTS_WRITE = "payments:write";
    public static final String REFUNDS_READ = "refunds:read";
    public static final String REFUNDS_WRITE = "refunds:write";
    public static final String CONNECTORS_READ = "connectors:read";
    public static final String CONNECTORS_MANAGE = "connectors:manage";
    public static final String ROUTING_READ = "routing:read";
    public static final String ROUTING_MANAGE = "routing:manage";
    public static final String RECONCILIATION_READ = "reconciliation:read";
    public static final String RECONCILIATION_MANAGE = "reconciliation:manage";
    public static final String DEVELOPERS_MANAGE = "developers:manage";
    public static final String EVENTS_READ = "events:read";
    public static final String AUDIT_READ = "audit:read";
    public static final String ANALYTICS_READ = "analytics:read";
    public static final String TEAM_MANAGE = "team:manage";
    public static final String MERCHANT_MANAGE = "merchant:manage";

    public static final List<String> ALL = List.of(PAYMENTS_READ, PAYMENTS_WRITE, REFUNDS_READ, REFUNDS_WRITE,
            CONNECTORS_READ, CONNECTORS_MANAGE, ROUTING_READ, ROUTING_MANAGE, RECONCILIATION_READ,
            RECONCILIATION_MANAGE, DEVELOPERS_MANAGE, EVENTS_READ, AUDIT_READ, ANALYTICS_READ, TEAM_MANAGE,
            MERCHANT_MANAGE);

    /** Scopes an API key may carry. Keys can never manage credentials, team members or other keys. */
    public static final Set<String> API_KEY_SCOPES = Set.of(PAYMENTS_READ, PAYMENTS_WRITE, REFUNDS_READ,
            REFUNDS_WRITE, EVENTS_READ, ANALYTICS_READ, RECONCILIATION_READ, CONNECTORS_READ, ROUTING_READ);

    public static final List<String> DEFAULT_API_KEY_SCOPES = List.of(PAYMENTS_READ, PAYMENTS_WRITE, REFUNDS_READ,
            REFUNDS_WRITE, EVENTS_READ);

    private Permissions() {
    }
}
