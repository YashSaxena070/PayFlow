package com.payflow.notification.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.json.Json;
import com.payflow.notification.domain.WebhookDelivery;

import java.time.Instant;
import java.util.UUID;

public record DeliveryResponse(
        UUID id,
        UUID endpointId,
        String endpointUrl,
        UUID eventId,
        String eventType,
        String status,
        int attemptCount,
        Instant nextAttemptAt,
        Instant lastAttemptAt,
        Integer lastResponseStatus,
        String lastResponseBody,
        String lastError,
        Long lastDurationMs,
        Instant createdAt,
        /** The exact body that is signed and sent; only included when a single delivery is fetched. */
        JsonNode payload
) {
    public static DeliveryResponse summary(WebhookDelivery d, String endpointUrl) {
        return of(d, endpointUrl, null);
    }

    public static DeliveryResponse detail(WebhookDelivery d, String endpointUrl) {
        return of(d, endpointUrl, Json.tree(d.getPayload()));
    }

    private static DeliveryResponse of(WebhookDelivery d, String endpointUrl, JsonNode payload) {
        return new DeliveryResponse(d.getId(), d.getEndpointId(), endpointUrl, d.getEventId(), d.getEventType(),
                d.getStatus().name(), d.getAttemptCount(), d.getNextAttemptAt(), d.getLastAttemptAt(),
                d.getLastResponseStatus(), d.getLastResponseBody(), d.getLastError(), d.getLastDurationMs(),
                d.getCreatedAt(), payload);
    }
}
