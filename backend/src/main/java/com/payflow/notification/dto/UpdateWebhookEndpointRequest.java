package com.payflow.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Fields left null are not changed. */
public record UpdateWebhookEndpointRequest(
        @Size(max = 1000) String url,
        @Size(max = 255) String description,
        @Size(min = 1, max = 50) List<@NotBlank @Size(max = 100) String> events,
        Boolean enabled
) {
}
