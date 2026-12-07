package com.payflow.notification.dto;

/**
 * The signing secret of an endpoint. Returned when an endpoint is created, when its secret is rotated and when
 * an admin reveals it.
 */
public record WebhookSecretResponse(WebhookEndpointResponse endpoint, String secret) {
}
