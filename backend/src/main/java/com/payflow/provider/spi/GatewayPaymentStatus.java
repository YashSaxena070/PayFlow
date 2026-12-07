package com.payflow.provider.spi;

/** Gateway payment states, normalized across gateways. */
public enum GatewayPaymentStatus {
    /** Waiting for the customer; the checkout is still open. */
    PENDING,
    /** Authorized but not captured; FluxPay captures it. */
    AUTHORIZED,
    /** The customer finished; the gateway or bank is still confirming. */
    PROCESSING,
    SUCCEEDED,
    /** This attempt can no longer succeed (for example a declined PayU transaction). */
    FAILED,
    CANCELLED,
    EXPIRED
}
