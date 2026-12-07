package com.payflow.provider.spi;

import com.payflow.provider.domain.GatewayCode;

/** A failed gateway call, classified so callers can decide between failover, retry and giving up. */
public class GatewayException extends RuntimeException {

    private final GatewayCode gateway;
    private final GatewayErrorKind kind;
    private final Integer httpStatus;
    private final String providerErrorCode;

    public GatewayException(GatewayCode gateway, GatewayErrorKind kind, String message) {
        this(gateway, kind, message, null, null, null);
    }

    public GatewayException(GatewayCode gateway, GatewayErrorKind kind, String message, Integer httpStatus,
                            String providerErrorCode, Throwable cause) {
        super(message, cause);
        this.gateway = gateway;
        this.kind = kind;
        this.httpStatus = httpStatus;
        this.providerErrorCode = providerErrorCode;
    }

    public GatewayCode gateway() { return gateway; }
    public GatewayErrorKind kind() { return kind; }
    public Integer httpStatus() { return httpStatus; }
    public String providerErrorCode() { return providerErrorCode; }

    /** Stable failure code for API responses, e.g. {@code gateway_timeout}. */
    public String failureCode() {
        return switch (kind) {
            case CONFIGURATION -> "gateway_not_configured";
            case AUTHENTICATION -> "gateway_authentication_failed";
            case INVALID_REQUEST -> providerErrorCode != null ? "gateway_rejected:" + providerErrorCode : "gateway_rejected";
            case RATE_LIMITED -> "gateway_rate_limited";
            case SERVER_ERROR -> "gateway_error";
            case TIMEOUT -> "gateway_timeout";
            case CONNECT_FAILURE -> "gateway_unreachable";
            case NETWORK -> "gateway_network_error";
            case CIRCUIT_OPEN -> "gateway_circuit_open";
            case UNEXPECTED_RESPONSE -> "gateway_unexpected_response";
            case UNSUPPORTED -> "gateway_unsupported";
        };
    }
}
