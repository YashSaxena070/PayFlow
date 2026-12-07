package com.payflow.checkout.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.payflow.provider.spi.NextAction;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the hosted payment page needs. Contains nothing the customer holding the link should not see. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CheckoutSessionResponse(
        UUID id,
        String status,
        long amount,
        String currency,
        String description,
        String orderId,
        Merchant merchant,
        Customer customer,
        String paymentMethod,
        List<String> availableMethods,
        String connector,
        String connectorName,
        String mode,
        NextAction nextAction,
        String attemptStatus,
        String failureMessage,
        boolean canRetry,
        boolean canCancel,
        int attemptsUsed,
        int maxAttempts,
        String returnUrl,
        Instant expiresAt,
        Instant succeededAt
) {
    public record Merchant(String name, String brandColor, String supportEmail, String websiteUrl) {
    }

    public record Customer(String name, String email, String phone) {
    }
}
