package com.payflow.webhook.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebhookEventResponse(
        UUID id,
        String connector,
        String providerEventId,
        String eventType,
        String status,
        String error,
        UUID paymentId,
        UUID attemptId,
        UUID refundId,
        String payload,
        Instant receivedAt,
        Instant processedAt
) {
}
