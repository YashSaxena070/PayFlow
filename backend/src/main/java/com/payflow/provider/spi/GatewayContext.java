package com.payflow.provider.spi;

import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;

import java.util.Map;
import java.util.UUID;

/** Resolved credentials and mode for one call to a gateway on behalf of a merchant connector. */
public record GatewayContext(
        UUID merchantId,
        UUID connectorId,
        GatewayCode gateway,
        ConnectorMode mode,
        Map<String, String> credentials,
        CredentialSource source
) {
    public String get(String key) {
        String value = credentials.get(key);
        return value == null || value.isBlank() ? null : value;
    }

    public String require(String key) {
        String value = get(key);
        if (value == null) {
            throw new GatewayException(gateway, GatewayErrorKind.CONFIGURATION, "Missing " + key + " for " + gateway.code());
        }
        return value;
    }

    public boolean live() {
        return mode == ConnectorMode.LIVE;
    }
}
