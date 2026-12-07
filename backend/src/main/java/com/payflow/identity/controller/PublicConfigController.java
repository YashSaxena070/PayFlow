package com.payflow.identity.controller;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.dto.PublicConfigResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Authentication")
public class PublicConfigController {

    private final PayflowProperties properties;

    public PublicConfigController(PayflowProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/v1/public/config")
    @Operation(summary = "Public deployment settings used by the sign-in page")
    public ApiResponse<PublicConfigResponse> config() {
        return ApiResponse.of(new PublicConfigResponse(properties.getSecurity().isSignupEnabled(),
                properties.getEnvironment()), CorrelationIdContext.get());
    }
}
