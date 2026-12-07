package com.payflow.identity.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.dto.ApiKeyResponse;
import com.payflow.identity.dto.CreateApiKeyRequest;
import com.payflow.identity.dto.CreatedApiKeyResponse;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.identity.service.ApiKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/api-keys")
@PreAuthorize("hasAuthority('developers:manage')")
@Tag(name = "API keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    public ApiKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @GetMapping
    @Operation(summary = "List API keys (secrets are never returned)")
    public ApiResponse<List<ApiKeyResponse>> list() {
        return ApiResponse.of(apiKeyService.list(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an API key; the secret is shown only in this response")
    public ApiResponse<CreatedApiKeyResponse> create(@Valid @RequestBody CreateApiKeyRequest request) {
        return ApiResponse.of(apiKeyService.create(CurrentPrincipal.requireUser(), request), CorrelationIdContext.get());
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Revoke an API key immediately")
    public ApiResponse<ApiKeyResponse> revoke(@PathVariable UUID id) {
        return ApiResponse.of(apiKeyService.revoke(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }
}
