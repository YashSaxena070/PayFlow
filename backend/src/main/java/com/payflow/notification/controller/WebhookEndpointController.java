package com.payflow.notification.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.notification.domain.DeliveryStatus;
import com.payflow.notification.dto.CreateWebhookEndpointRequest;
import com.payflow.notification.dto.DeliveryResponse;
import com.payflow.notification.dto.UpdateWebhookEndpointRequest;
import com.payflow.notification.dto.WebhookEndpointResponse;
import com.payflow.notification.dto.WebhookSecretResponse;
import com.payflow.notification.service.WebhookDeliveryService;
import com.payflow.notification.service.WebhookEndpointService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/webhook-endpoints")
@Tag(name = "Webhook endpoints", description = "Where FluxPay sends signed event notifications")
public class WebhookEndpointController {

    private final WebhookEndpointService endpoints;
    private final WebhookDeliveryService deliveries;

    public WebhookEndpointController(WebhookEndpointService endpoints, WebhookDeliveryService deliveries) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('events:read')")
    @Operation(summary = "List webhook endpoints with their delivery health over the last 24 hours")
    public ApiResponse<List<WebhookEndpointResponse>> list() {
        return ApiResponse.of(endpoints.list(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Register an endpoint; the response carries its signing secret")
    public ApiResponse<WebhookSecretResponse> create(@Valid @RequestBody CreateWebhookEndpointRequest request) {
        return ApiResponse.of(endpoints.create(CurrentPrincipal.merchantId(), request), CorrelationIdContext.get());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('events:read')")
    public ApiResponse<WebhookEndpointResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(endpoints.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Change the URL, subscribed events, description or enabled flag")
    public ApiResponse<WebhookEndpointResponse> update(@PathVariable UUID id,
                                                       @Valid @RequestBody UpdateWebhookEndpointRequest request) {
        return ApiResponse.of(endpoints.update(CurrentPrincipal.merchantId(), id, request), CorrelationIdContext.get());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('developers:manage')")
    public void delete(@PathVariable UUID id) {
        endpoints.delete(CurrentPrincipal.merchantId(), id);
    }

    @PostMapping("/{id}/rotate-secret")
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Replace the signing secret; the old one stops working immediately")
    public ApiResponse<WebhookSecretResponse> rotateSecret(@PathVariable UUID id) {
        return ApiResponse.of(endpoints.rotateSecret(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/{id}/reveal-secret")
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Show the current signing secret (audited)")
    public ApiResponse<WebhookSecretResponse> revealSecret(@PathVariable UUID id) {
        return ApiResponse.of(endpoints.revealSecret(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/{id}/test")
    @PreAuthorize("hasAuthority('developers:manage')")
    @Operation(summary = "Send a signed webhook.ping event now and return the endpoint's response")
    public ApiResponse<DeliveryResponse> test(@PathVariable UUID id) {
        return ApiResponse.of(deliveries.sendTest(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @GetMapping("/{id}/deliveries")
    @PreAuthorize("hasAuthority('events:read')")
    public ApiResponse<PageResponse<DeliveryResponse>> deliveries(@PathVariable UUID id,
                                                                  @RequestParam(required = false) DeliveryStatus status,
                                                                  @RequestParam(required = false) Integer page,
                                                                  @RequestParam(required = false) Integer size) {
        UUID merchantId = CurrentPrincipal.merchantId();
        endpoints.get(merchantId, id);
        return ApiResponse.of(deliveries.list(merchantId, id, status, null, page, size), CorrelationIdContext.get());
    }
}
