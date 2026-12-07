package com.payflow.notification.dto;

import com.payflow.notification.domain.WebhookEndpoint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record WebhookEndpointResponse(
        UUID id,
        String url,
        String description,
        List<String> events,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt,
        DeliveryStats last24Hours
) {
    /** Delivery outcomes for events created in the last 24 hours. */
    public record DeliveryStats(long succeeded, long failed, long pending, Instant lastAttemptAt) {
        public static final DeliveryStats EMPTY = new DeliveryStats(0, 0, 0, null);
    }

    public static WebhookEndpointResponse from(WebhookEndpoint e, DeliveryStats stats) {
        return new WebhookEndpointResponse(e.getId(), e.getUrl(), e.getDescription(), e.events(), e.isEnabled(),
                e.getCreatedAt(), e.getUpdatedAt(), stats == null ? DeliveryStats.EMPTY : stats);
    }
}
