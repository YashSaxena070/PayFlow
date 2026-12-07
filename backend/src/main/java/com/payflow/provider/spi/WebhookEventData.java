package com.payflow.provider.spi;

import java.util.UUID;

/**
 * One normalized event extracted from a verified gateway notification.
 * Payment events locate the attempt by {@code attemptId} (when the gateway echoes FluxPay's id) or by
 * {@code providerReference}; refund events by {@code refundId} or {@code providerRefundReference}.
 */
public record WebhookEventData(
        String providerEventId,
        String eventType,
        Kind kind,
        UUID attemptId,
        String providerReference,
        StatusResult paymentStatus,
        UUID refundId,
        String providerRefundReference,
        RefundResult refundStatus
) {
    public enum Kind { PAYMENT, REFUND, IGNORED }

    public static WebhookEventData payment(String eventId, String type, UUID attemptId, String reference, StatusResult status) {
        return new WebhookEventData(eventId, type, Kind.PAYMENT, attemptId, reference, status, null, null, null);
    }

    public static WebhookEventData refund(String eventId, String type, UUID refundId, String refundReference, RefundResult status) {
        return new WebhookEventData(eventId, type, Kind.REFUND, null, null, null, refundId, refundReference, status);
    }

    public static WebhookEventData ignored(String eventId, String type) {
        return new WebhookEventData(eventId, type, Kind.IGNORED, null, null, null, null, null, null);
    }
}
