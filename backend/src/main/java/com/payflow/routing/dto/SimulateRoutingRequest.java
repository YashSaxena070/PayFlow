package com.payflow.routing.dto;

import com.payflow.provider.spi.CustomerInfo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.Map;

/** A hypothetical payment to route. {@code amount} is in minor units (e.g. paise, cents). */
public record SimulateRoutingRequest(
        @NotNull @Positive Long amount,
        @NotBlank String currency,
        String paymentMethod,
        CustomerInfo customer,
        Map<String, String> metadata,
        String connector
) {
}
