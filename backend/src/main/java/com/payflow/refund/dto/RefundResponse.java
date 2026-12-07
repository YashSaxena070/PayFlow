package com.payflow.refund.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.payflow.refund.domain.Refund;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RefundResponse(
        UUID id,
        UUID paymentId,
        UUID attemptId,
        String status,
        long amount,
        String currency,
        String reason,
        String connector,
        String providerRefundReference,
        String failureCode,
        String failureMessage,
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt
) {
    public static RefundResponse from(Refund r) {
        return new RefundResponse(r.getId(), r.getPaymentId(), r.getAttemptId(), r.getStatus().name(),
                r.getAmountMinor(), r.getCurrency(), r.getReason(), r.getProviderCode(), r.getProviderRefundReference(),
                r.getFailureCode(), r.getFailureMessage(), r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedAt(),
                r.getCompletedAt());
    }
}
