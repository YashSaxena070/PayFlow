package com.payflow.notification.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.notification.domain.DeliveryStatus;
import com.payflow.notification.dto.DeliveryResponse;
import com.payflow.notification.service.WebhookDeliveryService;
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
@RequestMapping("/api/v1/webhook-deliveries")
@Tag(name = "Webhook endpoints")
public class WebhookDeliveryController {

    private final WebhookDeliveryService deliveries;

    public WebhookDeliveryController(WebhookDeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('events:read')")
    @Operation(summary = "Delivery attempts across all endpoints, newest first")
    public ApiResponse<PageResponse<DeliveryResponse>> list(@RequestParam(required = false) UUID endpointId,
                                                            @RequestParam(required = false) DeliveryStatus status,
                                                            @RequestParam(required = false) UUID eventId,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        return ApiResponse.of(deliveries.list(CurrentPrincipal.merchantId(), endpointId, status, eventId, page, size),
                CorrelationIdContext.get());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('events:read')")
    @Operation(summary = "One delivery, including the exact payload that was signed")
    public ApiResponse<DeliveryResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(deliveries.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Send the delivery again now")
    public ApiResponse<DeliveryResponse> retry(@PathVariable UUID id) {
        return ApiResponse.of(deliveries.retry(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }
}
