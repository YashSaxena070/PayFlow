package com.payflow.provider.spi;

public record RefundResult(
        GatewayRefundStatus status,
        String providerRefundReference,
        String failureCode,
        String failureMessage,
        String rawStatus
) {
    public static RefundResult of(GatewayRefundStatus status, String reference, String rawStatus) {
        return new RefundResult(status, reference, null, null, rawStatus);
    }
}
