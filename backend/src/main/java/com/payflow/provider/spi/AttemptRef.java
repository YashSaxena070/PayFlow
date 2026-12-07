package com.payflow.provider.spi;

import java.util.UUID;

/** Identifies a payment attempt at the gateway. */
public record AttemptRef(
        UUID paymentId,
        UUID attemptId,
        String providerReference,
        String providerTransactionId,
        long amountMinor,
        String currency
) {
}
