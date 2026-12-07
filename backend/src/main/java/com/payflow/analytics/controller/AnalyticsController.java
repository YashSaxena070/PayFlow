package com.payflow.analytics.controller;

import com.payflow.analytics.dto.AnalyticsOverview;
import com.payflow.analytics.service.AnalyticsService;
import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/analytics")
@Tag(name = "Analytics")
public class AnalyticsController {

    private final AnalyticsService analytics;

    public AnalyticsController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('analytics:read')")
    @Operation(summary = "Volume, success rates, gateway performance, payment methods and decline reasons",
            description = "Pass either range (24h, 7d, 30d, 90d) or from/to as ISO-8601 instants. Buckets are hourly "
                    + "for windows up to 48 hours and daily otherwise, aligned to the given IANA timezone.")
    public ApiResponse<AnalyticsOverview> overview(
            @RequestParam(required = false) String range,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String timezone,
            @RequestParam(required = false) String currency) {
        Instant[] window = analytics.window(range, from, to);
        return ApiResponse.of(analytics.overview(CurrentPrincipal.merchantId(), window[0], window[1], timezone, currency),
                CorrelationIdContext.get());
    }
}
