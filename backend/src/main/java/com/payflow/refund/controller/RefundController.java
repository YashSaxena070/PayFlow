package com.payflow.refund.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.PayflowException;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.common.web.IdempotencyKeys;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.refund.domain.RefundStatus;
import com.payflow.refund.dto.CreateRefundRequest;
import com.payflow.refund.dto.RefundResponse;
import com.payflow.refund.service.RefundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Refunds")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    @PostMapping("/payments/{paymentId}/refunds")
    @PreAuthorize("hasAuthority('refunds:write')")
    @Operation(summary = "Refund a payment in full or in part",
            description = "Omit amount to refund everything still refundable. Requires an Idempotency-Key header.")
    public ResponseEntity<ApiResponse<RefundResponse>> create(
            @PathVariable UUID paymentId,
            @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) CreateRefundRequest request) {
        String key = IdempotencyKeys.require(idempotencyKey);
        AuthPrincipal principal = CurrentPrincipal.get();
        RefundService.CreatedRefund created = refunds.create(principal.merchantId(), paymentId,
                request == null ? new CreateRefundRequest(null, null) : request, key, principal.actorLabel());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(created.replayed() ? HttpStatus.OK : HttpStatus.CREATED);
        if (created.replayed()) {
            response.header(IdempotencyKeys.REPLAYED_HEADER, "true");
        }
        return response.body(ApiResponse.of(created.refund(), CorrelationIdContext.get()));
    }

    @GetMapping("/payments/{paymentId}/refunds")
    @PreAuthorize("hasAuthority('refunds:read')")
    public ApiResponse<List<RefundResponse>> forPayment(@PathVariable UUID paymentId) {
        return ApiResponse.of(refunds.forPayment(CurrentPrincipal.merchantId(), paymentId), CorrelationIdContext.get());
    }

    @GetMapping("/refunds")
    @PreAuthorize("hasAuthority('refunds:read')")
    @Operation(summary = "List refunds, newest first")
    public ApiResponse<PageResponse<RefundResponse>> list(@RequestParam(required = false) String status,
                                                          @RequestParam(required = false) UUID paymentId,
                                                          @RequestParam(required = false) Integer page,
                                                          @RequestParam(required = false) Integer size) {
        RefundStatus parsed = null;
        if (status != null && !status.isBlank()) {
            try {
                parsed = RefundStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw PayflowException.validation("Unknown refund status '" + status + "'");
            }
        }
        return ApiResponse.of(refunds.list(CurrentPrincipal.merchantId(), parsed, paymentId, page, size),
                CorrelationIdContext.get());
    }

    @GetMapping("/refunds/{id}")
    @PreAuthorize("hasAuthority('refunds:read')")
    public ApiResponse<RefundResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(refunds.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/refunds/{id}/sync")
    @PreAuthorize("hasAuthority('refunds:write')")
    @Operation(summary = "Fetch the refund's latest status from the gateway")
    public ApiResponse<RefundResponse> sync(@PathVariable UUID id) {
        return ApiResponse.of(refunds.sync(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }
}
