package com.payflow.analytics.service;

import com.payflow.analytics.dto.AnalyticsOverview;
import com.payflow.analytics.dto.AnalyticsOverview.ConnectorRow;
import com.payflow.analytics.dto.AnalyticsOverview.DeclineRow;
import com.payflow.analytics.dto.AnalyticsOverview.MethodRow;
import com.payflow.analytics.dto.AnalyticsOverview.RefundSummary;
import com.payflow.analytics.dto.AnalyticsOverview.SeriesPoint;
import com.payflow.analytics.dto.AnalyticsOverview.Totals;
import com.payflow.analytics.dto.AnalyticsOverview.Window;
import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.provider.domain.Provider;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.reconciliation.domain.ReconciliationCase;
import com.payflow.reconciliation.repository.ReconciliationCaseRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Aggregates for the dashboard, straight from the transactional tables. Every query is bounded by merchant and
 * time window, which the (merchant_id, created_at) and attempt indexes cover.
 */
@Service
public class AnalyticsService {

    private static final Duration MAX_WINDOW = Duration.ofDays(366);
    private static final Duration HOURLY_UP_TO = Duration.ofHours(48);

    private final JdbcTemplate jdbc;
    private final ProviderCatalog catalog;
    private final ReconciliationCaseRepository cases;
    private final Clock clock;

    public AnalyticsService(JdbcTemplate jdbc, ProviderCatalog catalog, ReconciliationCaseRepository cases,
                            Clock clock) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.cases = cases;
        this.clock = clock;
    }

    /** Resolves the window from either an explicit from/to or a range such as 24h, 7d, 30d or 90d. */
    public Instant[] window(String range, Instant from, Instant to) {
        Instant end = to != null ? to : clock.instant();
        Instant start;
        if (from != null) {
            start = from;
        } else {
            String r = range == null || range.isBlank() ? "30d" : range.strip().toLowerCase(Locale.ROOT);
            try {
                long amount = Long.parseLong(r.substring(0, r.length() - 1));
                start = switch (r.charAt(r.length() - 1)) {
                    case 'h' -> end.minus(Duration.ofHours(amount));
                    case 'd' -> end.minus(Duration.ofDays(amount));
                    default -> throw new NumberFormatException();
                };
            } catch (RuntimeException e) {
                throw PayflowException.validation("range must look like 24h, 7d, 30d or 90d");
            }
        }
        if (!start.isBefore(end)) {
            throw PayflowException.validation("from must be before to");
        }
        if (Duration.between(start, end).compareTo(MAX_WINDOW) > 0) {
            throw PayflowException.validation("The window can be at most 366 days");
        }
        return new Instant[]{start, end};
    }

    @Transactional(readOnly = true)
    public AnalyticsOverview overview(UUID merchantId, Instant from, Instant to, String timezone, String currency) {
        ZoneId zone = zone(timezone);
        Map<String, Map<String, long[]>> byCurrency = statusTotals(merchantId, from, to);
        List<String> currencies = byCurrency.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<String, Map<String, long[]>> e) ->
                        e.getValue().values().stream().mapToLong(v -> v[0]).sum()).reversed())
                .map(Map.Entry::getKey).toList();
        String selected = currency != null && !currency.isBlank() ? Money.normalizeCurrency(currency)
                : currencies.isEmpty() ? null : currencies.get(0);

        Duration span = Duration.between(from, to);
        Instant previousFrom = from.minus(span);
        Totals totals = totals(byCurrency, selected);
        Totals previous = totals(statusTotals(merchantId, previousFrom, from), selected);

        boolean hourly = span.compareTo(HOURLY_UP_TO) <= 0;
        List<SeriesPoint> series = series(merchantId, from, to, zone, hourly ? 3600 : 86400, selected);

        return new AnalyticsOverview(
                new Window(from, to, zone.getId(), hourly ? "hour" : "day"),
                selected, currencies, totals, previous, series,
                connectors(merchantId, from, to, selected),
                methods(merchantId, from, to),
                declines(merchantId, from, to),
                refunds(merchantId, from, to, selected),
                cases.countByMerchantIdAndCaseStatus(merchantId, ReconciliationCase.OPEN));
    }

    // -------------------------------------------------------------------------------------------------------------

    /** currency -> status -> [count, amount, refunded]. */
    private Map<String, Map<String, long[]>> statusTotals(UUID merchantId, Instant from, Instant to) {
        Map<String, Map<String, long[]>> result = new LinkedHashMap<>();
        jdbc.query("""
                SELECT p.currency AS currency, p.status AS status, COUNT(*) AS n,
                       COALESCE(SUM(p.amount_minor), 0) AS amount,
                       COALESCE(SUM(p.amount_refunded_minor), 0) AS refunded
                  FROM payments p
                 WHERE p.merchant_id = ? AND p.created_at >= ? AND p.created_at < ?
                 GROUP BY p.currency, p.status
                """, rs -> {
            result.computeIfAbsent(rs.getString("currency"), k -> new HashMap<>())
                    .put(rs.getString("status"), new long[]{rs.getLong("n"), rs.getLong("amount"), rs.getLong("refunded")});
        }, merchantId, ts(from), ts(to));
        return result;
    }

    private static Totals totals(Map<String, Map<String, long[]>> byCurrency, String currency) {
        long payments = 0, succeeded = 0, failed = 0, open = 0, abandoned = 0;
        for (Map<String, long[]> statuses : byCurrency.values()) {
            for (Map.Entry<String, long[]> e : statuses.entrySet()) {
                long n = e.getValue()[0];
                payments += n;
                switch (e.getKey()) {
                    case "SUCCEEDED" -> succeeded += n;
                    case "FAILED" -> failed += n;
                    case "CANCELLED", "EXPIRED" -> abandoned += n;
                    default -> open += n;
                }
            }
        }
        long[] paid = currency == null ? null : byCurrency.getOrDefault(currency, Map.of()).get("SUCCEEDED");
        long gross = paid == null ? 0 : paid[1];
        long refunded = paid == null ? 0 : paid[2];
        long paidCount = paid == null ? 0 : paid[0];
        long finished = succeeded + failed + abandoned;
        return new Totals(payments, succeeded, failed, open, abandoned,
                finished == 0 ? null : (double) succeeded / finished,
                gross, refunded, gross - refunded, paidCount == 0 ? null : gross / paidCount);
    }

    private List<SeriesPoint> series(UUID merchantId, Instant from, Instant to, ZoneId zone, int bucketSeconds,
                                     String currency) {
        int offset = zone.getRules().getOffset(to).getTotalSeconds();
        // offset and bucket size are integers computed here, never user text, so inlining them is safe; it keeps
        // the bucket expression identical in SELECT and GROUP BY on every database.
        String bucket = "FLOOR((EXTRACT(EPOCH FROM p.created_at) + " + offset + ") / " + bucketSeconds + ")";
        Map<Long, long[]> rows = new HashMap<>();
        jdbc.query("""
                SELECT t.bucket AS bucket, COUNT(*) AS n,
                       SUM(CASE WHEN t.status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS succeeded,
                       SUM(CASE WHEN t.status = 'FAILED' THEN 1 ELSE 0 END) AS failed,
                       SUM(CASE WHEN t.status = 'SUCCEEDED' AND t.currency = ? THEN t.amount_minor ELSE 0 END) AS volume
                  FROM (SELECT %s AS bucket, p.status AS status, p.currency AS currency, p.amount_minor AS amount_minor
                          FROM payments p
                         WHERE p.merchant_id = ? AND p.created_at >= ? AND p.created_at < ?) t
                 GROUP BY t.bucket
                """.formatted(bucket), rs -> {
            rows.put(rs.getLong("bucket"), new long[]{rs.getLong("n"), rs.getLong("succeeded"), rs.getLong("failed"),
                    rs.getLong("volume")});
        }, currency == null ? "" : currency, merchantId, ts(from), ts(to));

        long first = Math.floorDiv(from.getEpochSecond() + offset, bucketSeconds);
        long last = Math.floorDiv(to.getEpochSecond() - 1 + offset, bucketSeconds);
        List<SeriesPoint> points = new ArrayList<>();
        for (long b = first; b <= last; b++) {
            long[] v = rows.getOrDefault(b, new long[4]);
            points.add(new SeriesPoint(Instant.ofEpochSecond(b * bucketSeconds - offset), v[0], v[1], v[2], v[3]));
        }
        return points;
    }

    private List<ConnectorRow> connectors(UUID merchantId, Instant from, Instant to, String currency) {
        List<ConnectorRow> rows = new ArrayList<>();
        jdbc.query("""
                SELECT a.provider_id AS provider_id, COUNT(*) AS attempts,
                       SUM(CASE WHEN a.status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS succeeded,
                       SUM(CASE WHEN a.status IN ('FAILED', 'ERROR') THEN 1 ELSE 0 END) AS failed,
                       SUM(CASE WHEN a.status = 'SUCCEEDED' AND p.currency = ? THEN a.amount_minor ELSE 0 END) AS volume,
                       AVG(a.latency_ms) AS latency
                  FROM payment_attempts a
                  JOIN payments p ON p.id = a.payment_id
                 WHERE p.merchant_id = ? AND a.submitted_at >= ? AND a.submitted_at < ?
                 GROUP BY a.provider_id
                """, rs -> {
            UUID providerId = rs.getObject("provider_id", UUID.class);
            Provider provider = catalog.byId(providerId).orElse(null);
            long succeeded = rs.getLong("succeeded");
            long failed = rs.getLong("failed");
            rows.add(new ConnectorRow(provider == null ? "unknown" : provider.getCode(),
                    provider == null ? "Unknown" : provider.getDisplayName(), rs.getLong("attempts"), succeeded, failed,
                    rate(succeeded, succeeded + failed), rs.getLong("volume"), nullableDouble(rs, "latency")));
        }, currency == null ? "" : currency, merchantId, ts(from), ts(to));
        rows.sort(Comparator.comparingLong(ConnectorRow::attempts).reversed());
        return rows;
    }

    private List<MethodRow> methods(UUID merchantId, Instant from, Instant to) {
        List<MethodRow> rows = new ArrayList<>();
        jdbc.query("""
                SELECT COALESCE(p.payment_method, 'unspecified') AS method, COUNT(*) AS n,
                       SUM(CASE WHEN p.status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS succeeded,
                       SUM(CASE WHEN p.status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'EXPIRED') THEN 1 ELSE 0 END) AS finished
                  FROM payments p
                 WHERE p.merchant_id = ? AND p.created_at >= ? AND p.created_at < ?
                 GROUP BY COALESCE(p.payment_method, 'unspecified')
                """, rs -> {
            long succeeded = rs.getLong("succeeded");
            rows.add(new MethodRow(rs.getString("method"), rs.getLong("n"), succeeded,
                    rate(succeeded, rs.getLong("finished"))));
        }, merchantId, ts(from), ts(to));
        rows.sort(Comparator.comparingLong(MethodRow::payments).reversed());
        return rows;
    }

    private List<DeclineRow> declines(UUID merchantId, Instant from, Instant to) {
        return jdbc.query("""
                SELECT a.failure_code AS code, MAX(a.failure_message_safe) AS message, COUNT(*) AS n
                  FROM payment_attempts a
                  JOIN payments p ON p.id = a.payment_id
                 WHERE p.merchant_id = ? AND a.submitted_at >= ? AND a.submitted_at < ?
                   AND a.status IN ('FAILED', 'ERROR') AND a.failure_code IS NOT NULL
                 GROUP BY a.failure_code
                 ORDER BY COUNT(*) DESC
                 LIMIT 8
                """, (rs, i) -> new DeclineRow(rs.getString("code"), rs.getString("message"), rs.getLong("n")),
                merchantId, ts(from), ts(to));
    }

    private RefundSummary refunds(UUID merchantId, Instant from, Instant to, String currency) {
        long[] totals = new long[5];
        jdbc.query("""
                SELECT r.status AS status, COUNT(*) AS n,
                       COALESCE(SUM(CASE WHEN r.currency = ? THEN r.amount_minor ELSE 0 END), 0) AS amount
                  FROM refunds r
                 WHERE r.merchant_id = ? AND r.created_at >= ? AND r.created_at < ?
                 GROUP BY r.status
                """, rs -> {
            long n = rs.getLong("n");
            totals[0] += n;
            switch (rs.getString("status")) {
                case "SUCCEEDED" -> {
                    totals[1] += n;
                    totals[4] += rs.getLong("amount");
                }
                case "PENDING" -> totals[2] += n;
                default -> totals[3] += n;
            }
        }, currency == null ? "" : currency, merchantId, ts(from), ts(to));
        return new RefundSummary(totals[0], totals[1], totals[2], totals[3], totals[4]);
    }

    private static ZoneId zone(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(timezone.strip());
        } catch (DateTimeException e) {
            throw PayflowException.validation("timezone must be an IANA zone such as Asia/Kolkata or UTC");
        }
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Double rate(long part, long whole) {
        return whole == 0 ? null : (double) part / whole;
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
