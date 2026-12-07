package com.payflow.provider.spi;

public enum GatewayErrorKind {
    CONFIGURATION,
    AUTHENTICATION,
    INVALID_REQUEST,
    RATE_LIMITED,
    SERVER_ERROR,
    TIMEOUT,
    CONNECT_FAILURE,
    NETWORK,
    CIRCUIT_OPEN,
    UNEXPECTED_RESPONSE,
    UNSUPPORTED;

    /** Failures that say the gateway is unhealthy and should open its circuit breaker. */
    public boolean countsTowardsCircuit() {
        return this == RATE_LIMITED || this == SERVER_ERROR || this == TIMEOUT || this == CONNECT_FAILURE || this == NETWORK;
    }

    /** The request may have reached the gateway and taken effect even though no clear answer came back. */
    public boolean outcomeUnknown() {
        return this == TIMEOUT || this == NETWORK || this == SERVER_ERROR || this == UNEXPECTED_RESPONSE;
    }
}
