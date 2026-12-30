package com.payflow.provider.controller;

import jakarta.validation.constraints.Size;
import com.payflow.notification.email.AccountAlerts;
import com.payflow.identity.service.EmailVerificationService;
import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.provider.dto.ConnectorResponse;
import com.payflow.provider.dto.ConnectorVerificationResponse;
import com.payflow.provider.dto.UpdateConnectorRequest;
import com.payflow.identity.service.StepUpAuth;
import com.payflow.provider.service.ConnectorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/connectors")
@Tag(name = "Connectors")
public class ConnectorController {

    private final ConnectorService connectorService;

    private final StepUpAuth stepUp;
    private final EmailVerificationService emailVerification;
    private final AccountAlerts alerts;

    public record ConfirmRequest(@Size(max = 128) String currentPassword, @Size(max = 20) String otp) {
        @Override
        public String toString() { return "ConfirmRequest[currentPassword=[redacted]]"; }
    }

    public ConnectorController(ConnectorService connectorService, StepUpAuth stepUp,
                               EmailVerificationService emailVerification, AccountAlerts alerts) {
        this.stepUp = stepUp;
        this.emailVerification = emailVerification;
        this.alerts = alerts;
        this.connectorService = connectorService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('connectors:read')")
    @Operation(summary = "List gateway connectors with their status, credentials hint and webhook URL")
    public ApiResponse<List<ConnectorResponse>> list() {
        return ApiResponse.of(connectorService.list(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @GetMapping("/{code}")
    @PreAuthorize("hasAuthority('connectors:read')")
    public ApiResponse<ConnectorResponse> get(@PathVariable String code) {
        return ApiResponse.of(connectorService.get(CurrentPrincipal.merchantId(), code), CorrelationIdContext.get());
    }

    @PutMapping("/{code}")
    @PreAuthorize("hasAuthority('connectors:manage')")
    @Operation(summary = "Save credentials, enable or disable, and set priority and weight")
    public ApiResponse<ConnectorResponse> update(@PathVariable String code, @Valid @RequestBody UpdateConnectorRequest request) {
        CurrentPrincipal.requireUser();
        boolean newKeys = request.credentials() != null && !request.credentials().isEmpty();
        if (newKeys) {
            emailVerification.requireVerified(CurrentPrincipal.get().userId());
            stepUp.confirmPassword(CurrentPrincipal.get(), request.currentPassword(), request.otp());
        }
        ConnectorResponse updated = connectorService.update(CurrentPrincipal.merchantId(), code, request);
        if (newKeys) {
            alerts.gatewayKeysChanged(CurrentPrincipal.merchantId(), updated.displayName(),
                    CurrentPrincipal.get().actorLabel(), false);
        }
        return ApiResponse.of(updated, CorrelationIdContext.get());
    }

    @DeleteMapping("/{code}/credentials")
    @PreAuthorize("hasAuthority('connectors:manage')")
    @Operation(summary = "Delete the merchant's stored credentials for a gateway")
    public ApiResponse<ConnectorResponse> removeCredentials(@PathVariable String code,
                                                           @Valid @RequestBody(required = false) ConfirmRequest request) {
        CurrentPrincipal.requireUser();
        // Removing keys stops a merchant's payments, so it needs the same confirmation as changing them.
        stepUp.confirmPassword(CurrentPrincipal.get(), request == null ? null : request.currentPassword(),
                request == null ? null : request.otp());
        ConnectorResponse updated = connectorService.removeCredentials(CurrentPrincipal.merchantId(), code);
        alerts.gatewayKeysChanged(CurrentPrincipal.merchantId(), updated.displayName(),
                CurrentPrincipal.get().actorLabel(), true);
        return ApiResponse.of(updated, CorrelationIdContext.get());
    }

    @PostMapping("/{code}/verify")
    @PreAuthorize("hasAuthority('connectors:manage')")
    @Operation(summary = "Test the credentials with a harmless authenticated call to the gateway")
    public ApiResponse<ConnectorVerificationResponse> verify(@PathVariable String code) {
        return ApiResponse.of(connectorService.verify(CurrentPrincipal.merchantId(), code), CorrelationIdContext.get());
    }
}
