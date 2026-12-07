package com.payflow.payment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Creates a payment and starts it at the gateway the router picks.
 *
 * @param amount           amount in minor units of the currency (paise, cents)
 * @param paymentMethod    CARD, UPI, NETBANKING, WALLET, PAYLATER or BANK_TRANSFER; omit to let the customer choose
 * @param returnUrl        where the hosted checkout sends the customer when the payment is final
 * @param connector        force one connector (skips routing rules and failover)
 * @param expiresInMinutes how long the customer has to pay (5 minutes to 7 days, default 30 minutes)
 */
public record CreatePaymentRequest(
        @NotNull @Positive Long amount,
        @NotBlank String currency,
        @Size(max = 100) String orderId,
        @Size(max = 500) String description,
        String paymentMethod,
        @Valid CustomerRequest customer,
        @Size(max = 1000) String returnUrl,
        Map<String, String> metadata,
        String connector,
        @Min(5) @Max(10080) Integer expiresInMinutes
) {
}
