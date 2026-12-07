package com.payflow.provider.service;

import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.GatewayContext;

import java.util.Map;
import java.util.UUID;

/**
 * A merchant connector with its effective credentials. {@code unavailableReason} explains why a connector that
 * is switched on still cannot take payments (missing credentials, live keys in a sandbox deployment, ...).
 */
public record ResolvedConnector(
        UUID merchantId,
        GatewayCode code,
        UUID providerId,
        UUID connectorId,
        boolean enabled,
        int priority,
        int weight,
        ConnectorMode mode,
        CredentialSource source,
        Map<String, String> credentials,
        String unavailableReason
) {
    public boolean usable() {
        return enabled && unavailableReason == null;
    }

    public boolean configured() {
        return source != CredentialSource.NONE && unavailableReason == null;
    }

    public GatewayContext context() {
        return new GatewayContext(merchantId, connectorId, code, mode, credentials, source);
    }
}
