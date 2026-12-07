package com.payflow.reconciliation.dto;

import com.payflow.reconciliation.domain.ReconciliationCase;

import java.time.Instant;
import java.util.UUID;

public record CaseResponse(
        UUID id,
        String type,
        String typeLabel,
        String status,
        UUID paymentId,
        UUID attemptId,
        UUID refundId,
        String expectedStatus,
        String providerStatus,
        String details,
        String resolution,
        String resolutionReason,
        String resolvedBy,
        Instant createdAt,
        Instant resolvedAt
) {
    public static CaseResponse from(ReconciliationCase c) {
        return new CaseResponse(c.getId(), c.getCaseType().name(), c.getCaseType().label(), c.getCaseStatus(),
                c.getPaymentId(), c.getAttemptId(), c.getRefundId(), c.getExpectedStatus(), c.getProviderStatus(),
                c.getDetails(), c.getResolution() == null ? null : c.getResolution().name(), c.getResolutionReason(),
                c.getResolvedBy(), c.getCreatedAt(), c.getResolvedAt());
    }
}
