package com.payflow.merchant.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.merchant.dto.MerchantResponse;
import com.payflow.merchant.dto.UpdateMerchantRequest;
import com.payflow.merchant.service.MerchantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/merchant")
@Tag(name = "Merchant settings")
public class MerchantController {

    private final MerchantService merchantService;

    public MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    @GetMapping
    @Operation(summary = "Get the authenticated merchant's settings")
    public ApiResponse<MerchantResponse> get() {
        return ApiResponse.of(merchantService.get(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @PatchMapping
    @PreAuthorize("hasAuthority('merchant:manage')")
    @Operation(summary = "Update merchant settings (business name, support email, return URL, branding)")
    public ApiResponse<MerchantResponse> update(@Valid @RequestBody UpdateMerchantRequest request) {
        return ApiResponse.of(merchantService.update(CurrentPrincipal.merchantId(), request), CorrelationIdContext.get());
    }
}
