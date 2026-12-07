package com.payflow.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.provider.spi.NextAction;
import com.payflow.routing.engine.RoutingDecision;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A payment. Amounts are in minor units. {@code clientSecret} is only returned when the payment is created;
 * {@code checkoutUrl} is the hosted payment page to send the customer to.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentResponse(
        UUID id,
        String status,
        long amount,
        long amountRefunded,
        long amountRefundable,
        String currency,
        String orderId,
        String description,
        String paymentMethod,
        CustomerInfo customer,
        Map<String, String> metadata,
        String connector,
        String mode,
        int attemptCount,
        String failureCode,
        String failureMessage,
        String checkoutUrl,
        String clientSecret,
        NextAction nextAction,
        String returnUrl,
        RoutingDecision.Explanation routing,
        List<AttemptResponse> attempts,
        Instant expiresAt,
        Instant succeededAt,
        Instant createdAt,
        Instant updatedAt
) {
}
