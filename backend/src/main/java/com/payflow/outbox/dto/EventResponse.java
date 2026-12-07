package com.payflow.outbox.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.json.Json;
import com.payflow.notification.dto.DeliveryResponse;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.domain.OutboxEvent;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EventResponse(
        UUID id,
        String type,
        String description,
        String objectType,
        UUID objectId,
        Instant createdAt,
        Instant relayedAt,
        /** The event body exactly as delivered to webhook endpoints; only when a single event is fetched. */
        JsonNode payload,
        List<DeliveryResponse> deliveries
) {
    public static EventResponse summary(OutboxEvent e) {
        return new EventResponse(e.getId(), e.getEventType(), EventTypes.describe(e.getEventType()),
                e.getAggregateType(), e.getAggregateId(), e.getOccurredAt(), e.getPublishedAt(), null, null);
    }

    public static EventResponse detail(OutboxEvent e, List<DeliveryResponse> deliveries) {
        return new EventResponse(e.getId(), e.getEventType(), EventTypes.describe(e.getEventType()),
                e.getAggregateType(), e.getAggregateId(), e.getOccurredAt(), e.getPublishedAt(),
                Json.tree(e.getPayload()), deliveries);
    }
}
