package com.payflow.reconciliation.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.dto.CaseResponse;
import com.payflow.reconciliation.dto.ReconciliationRunResponse;
import com.payflow.reconciliation.dto.ReconciliationSummary;
import com.payflow.reconciliation.dto.ResolveCaseRequest;
import com.payflow.reconciliation.service.ReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reconciliation")
@Tag(name = "Reconciliation", description = "Payments and refunds FluxPay could not settle on its own")
public class ReconciliationController {

    private final ReconciliationService reconciliation;

    public ReconciliationController(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('reconciliation:read')")
    @Operation(summary = "Open cases by type, with the resolutions each type allows")
    public ApiResponse<ReconciliationSummary> summary() {
        return ApiResponse.of(reconciliation.summary(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @GetMapping("/cases")
    @PreAuthorize("hasAuthority('reconciliation:read')")
    @Operation(summary = "List cases, newest first")
    public ApiResponse<PageResponse<CaseResponse>> list(@RequestParam(required = false) String status,
                                                        @RequestParam(required = false) CaseType type,
                                                        @RequestParam(required = false) UUID paymentId,
                                                        @RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer size) {
        return ApiResponse.of(reconciliation.list(CurrentPrincipal.merchantId(), status, type, paymentId, page, size),
                CorrelationIdContext.get());
    }

    @GetMapping("/cases/{id}")
    @PreAuthorize("hasAuthority('reconciliation:read')")
    public ApiResponse<CaseResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(reconciliation.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/cases/{id}/resolve")
    @PreAuthorize("hasAuthority('reconciliation:manage')")
    @Operation(summary = "Record what was confirmed with the gateway and settle the payment or refund accordingly")
    public ApiResponse<CaseResponse> resolve(@PathVariable UUID id, @Valid @RequestBody ResolveCaseRequest request) {
        return ApiResponse.of(reconciliation.resolve(CurrentPrincipal.merchantId(), id, request),
                CorrelationIdContext.get());
    }

    @PostMapping("/run")
    @PreAuthorize("hasAuthority('reconciliation:manage')")
    @Operation(summary = "Check open payments and pending refunds with their gateways now")
    public ApiResponse<ReconciliationRunResponse> run() {
        return ApiResponse.of(reconciliation.runNow(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }
}
