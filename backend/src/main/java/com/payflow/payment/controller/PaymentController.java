package com.payflow.payment.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.common.web.IdempotencyKeys;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.payment.dto.CancelPaymentRequest;
import com.payflow.payment.dto.CreatePaymentRequest;
import com.payflow.payment.dto.PaymentResponse;
import com.payflow.payment.dto.TimelineEntry;
import com.payflow.payment.service.PaymentService;
import com.payflow.payment.service.PaymentTimelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments")
public class PaymentController {

    private final PaymentService payments;
    private final PaymentTimelineService timeline;

    public PaymentController(PaymentService payments, PaymentTimelineService timeline) {
        this.payments = payments;
        this.timeline = timeline;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('payments:write')")
    @Operation(summary = "Create a payment",
            description = "Routes the payment to a gateway and starts it there. Send the customer to checkoutUrl, or "
                    + "handle nextAction yourself. Requires an Idempotency-Key header; repeating the request with the "
                    + "same key returns the same payment.")
    public ResponseEntity<ApiResponse<PaymentResponse>> create(
            @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        String key = IdempotencyKeys.require(idempotencyKey);
        PaymentService.CreatedPayment created = payments.create(CurrentPrincipal.merchantId(), request, key);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(created.replayed() ? HttpStatus.OK : HttpStatus.CREATED);
        if (created.replayed()) {
            response.header(IdempotencyKeys.REPLAYED_HEADER, "true");
        }
        return response.body(ApiResponse.of(created.payment(), CorrelationIdContext.get()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('payments:read')")
    @Operation(summary = "List payments, newest first")
    public ApiResponse<PageResponse<PaymentResponse>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String connector,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String paymentMethod,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.of(payments.list(CurrentPrincipal.merchantId(), status, connector, currency, paymentMethod, q,
                from, to, page, size), CorrelationIdContext.get());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('payments:read')")
    @Operation(summary = "Get a payment with its attempts and routing decision")
    public ApiResponse<PaymentResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(payments.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @GetMapping("/{id}/timeline")
    @PreAuthorize("hasAuthority('payments:read')")
    @Operation(summary = "Everything that happened to a payment, oldest first")
    public ApiResponse<List<TimelineEntry>> timeline(@PathVariable UUID id) {
        return ApiResponse.of(timeline.timeline(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('payments:write')")
    @Operation(summary = "Cancel a payment that is still waiting for the customer")
    public ApiResponse<PaymentResponse> cancel(@PathVariable UUID id,
                                               @Valid @RequestBody(required = false) CancelPaymentRequest request) {
        return ApiResponse.of(payments.cancel(CurrentPrincipal.merchantId(), id, request == null ? null : request.reason()),
                CorrelationIdContext.get());
    }

    @PostMapping("/{id}/sync")
    @PreAuthorize("hasAuthority('payments:write')")
    @Operation(summary = "Fetch the latest status from the gateway now")
    public ApiResponse<PaymentResponse> sync(@PathVariable UUID id) {
        return ApiResponse.of(payments.syncNow(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }
}
