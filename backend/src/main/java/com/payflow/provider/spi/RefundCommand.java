package com.payflow.provider.spi;

import java.util.UUID;

public record RefundCommand(
        UUID refundId,
        UUID paymentId,
        UUID attemptId,
        String providerReference,
        String providerTransactionId,
        String providerRefundReference,
        long amountMinor,
        String currency,
        String reason
) {
}
