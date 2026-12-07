package com.payflow.analytics.dto;

import java.time.Instant;
import java.util.List;

/**
 * Payment analytics for one merchant and time window, computed from the payments, attempts and refunds tables.
 * Amounts are in minor units of {@link #currency}; counts cover every currency.
 */
public record AnalyticsOverview(
        Window window,
        String currency,
        List<String> currencies,
        Totals totals,
        Totals previous,
        List<SeriesPoint> series,
        List<ConnectorRow> connectors,
        List<MethodRow> methods,
        List<DeclineRow> declines,
        RefundSummary refunds,
        long openCases
) {
    public record Window(Instant from, Instant to, String timezone, String granularity) {
    }

    /**
     * @param open        payments still waiting for the customer or the gateway
     * @param abandoned   cancelled or expired before paying
     * @param successRate succeeded / (payments that reached a final state), null when none did
     */
    public record Totals(long payments, long succeeded, long failed, long open, long abandoned, Double successRate,
                         long grossVolumeMinor, long refundedMinor, long netVolumeMinor, Long averageTicketMinor) {
    }

    public record SeriesPoint(Instant start, long payments, long succeeded, long failed, long volumeMinor) {
    }

    /** Attempt-level results per gateway; success rate counts declines and errors, not abandoned attempts. */
    public record ConnectorRow(String connector, String name, long attempts, long succeeded, long failed,
                               Double successRate, long volumeMinor, Double averageLatencyMs) {
    }

    public record MethodRow(String method, long payments, long succeeded, Double successRate) {
    }

    public record DeclineRow(String code, String message, long count) {
    }

    public record RefundSummary(long count, long succeeded, long pending, long failed, long amountMinor) {
    }
}
