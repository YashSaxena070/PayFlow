package com.payflow.provider.spi;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Everything an adapter needs to start one payment attempt at its gateway.
 *
 * @param returnUrl  FluxPay URL the gateway sends the customer back to after paying (success or failure)
 * @param cancelUrl  FluxPay URL used when the customer abandons the gateway page
 * @param webhookUrl FluxPay URL for gateway notifications (only passed to gateways that take it per payment)
 */
public record CreatePaymentCommand(
        UUID paymentId,
        UUID attemptId,
        int attemptNumber,
        String orderId,
        long amountMinor,
        String currency,
        String description,
        String paymentMethod,
        CustomerInfo customer,
        String merchantName,
        String returnUrl,
        String cancelUrl,
        String webhookUrl,
        Instant expiresAt,
        Map<String, String> metadata
) {
}
