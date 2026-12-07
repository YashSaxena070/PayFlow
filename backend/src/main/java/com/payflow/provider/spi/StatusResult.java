package com.payflow.provider.spi;

/**
 * A normalized gateway status. Failure fields may be present while the status is still PENDING, when the
 * customer's last try was declined but the gateway checkout stays open for another try.
 */
public record StatusResult(
        GatewayPaymentStatus status,
        String providerTransactionId,
        Long amountMinor,
        String currency,
        String paymentMethod,
        String failureCode,
        String failureMessage,
        String rawStatus
) {
    public static StatusResult of(GatewayPaymentStatus status, String rawStatus) {
        return new StatusResult(status, null, null, null, null, null, null, rawStatus);
    }

    public StatusResult withTransaction(String transactionId, Long amount, String currency, String method) {
        return new StatusResult(status, transactionId, amount, currency, method, failureCode, failureMessage, rawStatus);
    }

    public StatusResult withFailure(String code, String message) {
        return new StatusResult(status, providerTransactionId, amountMinor, currency, paymentMethod, code,
                truncate(message), rawStatus);
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 480 ? value : value.substring(0, 480);
    }
}
