package com.payflow.outbox.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.PayflowException;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.common.web.Pages;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.notification.service.WebhookDeliveryService;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.dto.EventResponse;
import com.payflow.outbox.repository.OutboxEventRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/events")
@Tag(name = "Events", description = "Everything that happened to your payments and refunds, as sent to webhooks")
public class EventController {

    private final OutboxEventRepository events;
    private final WebhookDeliveryService deliveries;

    public EventController(OutboxEventRepository events, WebhookDeliveryService deliveries) {
        this.events = events;
        this.deliveries = deliveries;
    }

    public record EventTypeResponse(String type, String description) {
    }

    @GetMapping("/types")
    @PreAuthorize("hasAuthority('events:read')")
    @Operation(summary = "Event types a webhook endpoint can subscribe to")
    public ApiResponse<List<EventTypeResponse>> types() {
        return ApiResponse.of(EventTypes.ALL.stream().map(t -> new EventTypeResponse(t, EventTypes.describe(t))).toList(),
                CorrelationIdContext.get());
    }

    @GetMapping
    @PreAuthorize("hasAuthority('events:read')")
    @Transactional(readOnly = true)
    @Operation(summary = "List events, newest first; filter by type or by the payment/refund they belong to")
    public ApiResponse<PageResponse<EventResponse>> list(@RequestParam(required = false) String type,
                                                         @RequestParam(required = false) UUID objectId,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        String eventType = type == null || type.isBlank() ? null : type.strip();
        return ApiResponse.of(PageResponse.of(events.search(CurrentPrincipal.merchantId(), eventType, objectId,
                Pages.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt"))), EventResponse::summary),
                CorrelationIdContext.get());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('events:read')")
    @Transactional(readOnly = true)
    @Operation(summary = "One event with its payload and webhook deliveries")
    public ApiResponse<EventResponse> get(@PathVariable UUID id) {
        UUID merchantId = CurrentPrincipal.merchantId();
        return ApiResponse.of(events.findByIdAndMerchantId(id, merchantId)
                .map(e -> EventResponse.detail(e, deliveries.forEvent(merchantId, id)))
                .orElseThrow(() -> PayflowException.notFound("Event")), CorrelationIdContext.get());
    }
}
