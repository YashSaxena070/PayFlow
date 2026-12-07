package com.payflow.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateWebhookEndpointRequest(
        @NotBlank @Size(max = 1000) String url,
        @Size(max = 255) String description,
        /** Event types to send, or ["*"] for every type. */
        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 100) String> events,
        Boolean enabled
) {
}
