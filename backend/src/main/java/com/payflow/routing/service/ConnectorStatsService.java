package com.payflow.routing.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.routing.engine.ConnectorStats;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-merchant connector success rates over the configured window, from finished attempts. Declines and
 * gateway errors count as failures; abandoned (expired or cancelled) attempts are left out. Cached briefly.
 */
@Service
public class ConnectorStatsService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);
    private static final String SQL = """
            SELECT a.provider_id AS provider_id,
                   COUNT(*) AS attempts,
                   SUM(CASE WHEN a.status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS successes
              FROM payment_attempts a
              JOIN payments p ON p.id = a.payment_id
             WHERE p.merchant_id = ?
               AND a.submitted_at >= ?
               AND a.status IN ('SUCCEEDED', 'FAILED', 'ERROR')
             GROUP BY a.provider_id
            """;

    private final JdbcTemplate jdbc;
    private final ProviderCatalog catalog;
    private final PayflowProperties properties;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public ConnectorStatsService(JdbcTemplate jdbc, ProviderCatalog catalog, PayflowProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.properties = properties;
        this.clock = clock;
    }

    public Map<GatewayCode, ConnectorStats> stats(UUID merchantId) {
        Instant now = clock.instant();
        Cached cached = cache.get(merchantId);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.stats();
        }
        Map<GatewayCode, ConnectorStats> fresh = load(merchantId, now.minus(properties.getRouting().getSuccessRateWindow()));
        if (cache.size() > 10_000) {
            cache.entrySet().removeIf(e -> !e.getValue().expiresAt().isAfter(now));
        }
        cache.put(merchantId, new Cached(fresh, now.plus(CACHE_TTL)));
        return fresh;
    }

    private Map<GatewayCode, ConnectorStats> load(UUID merchantId, Instant since) {
        Map<GatewayCode, ConnectorStats> stats = new EnumMap<>(GatewayCode.class);
        jdbc.query(SQL, rs -> {
            UUID providerId = rs.getObject("provider_id", UUID.class);
            ConnectorStats row = new ConnectorStats(rs.getLong("attempts"), rs.getLong("successes"));
            catalog.byId(providerId).flatMap(p -> GatewayCode.find(p.getCode())).ifPresent(code -> stats.put(code, row));
        }, merchantId, OffsetDateTime.ofInstant(since, ZoneOffset.UTC));
        return Map.copyOf(stats);
    }

    private record Cached(Map<GatewayCode, ConnectorStats> stats, Instant expiresAt) {
    }
}
