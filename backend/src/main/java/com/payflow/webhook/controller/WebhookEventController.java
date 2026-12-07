package com.payflow.webhook.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.webhook.dto.WebhookEventResponse;
import com.payflow.webhook.service.InboundWebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/gateway-events")
@Tag(name = "Gateway notifications")
public class WebhookEventController {

    private final InboundWebhookService service;

    public WebhookEventController(InboundWebhookService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('events:read')")
    @Operation(summary = "Notifications received from gateways for this account")
    public ApiResponse<PageResponse<WebhookEventResponse>> list(@RequestParam(required = false) String connector,
                                                                @RequestParam(required = false) String status,
                                                                @RequestParam(required = false) UUID paymentId,
                                                                @RequestParam(required = false) Integer page,
                                                                @RequestParam(required = false) Integer size) {
        return ApiResponse.of(service.list(CurrentPrincipal.merchantId(), connector, status, paymentId, page, size),
                CorrelationIdContext.get());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('events:read')")
    public ApiResponse<WebhookEventResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(service.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/{id}/replay")
    @PreAuthorize("hasAuthority('payments:write')")
    @Operation(summary = "Process a stored gateway notification again")
    public ApiResponse<WebhookEventResponse> replay(@PathVariable UUID id) {
        return ApiResponse.of(service.replay(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }
}
