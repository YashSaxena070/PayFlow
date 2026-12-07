package com.payflow.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AttemptResponse(
        UUID id,
        int attemptNumber,
        String connector,
        String status,
        String providerReference,
        String providerTransactionId,
        String paymentMethod,
        String mode,
        String credentialSource,
        String rawStatus,
        String failureCode,
        String failureMessage,
        Long latencyMs,
        Instant submittedAt,
        Instant completedAt
) {
}
