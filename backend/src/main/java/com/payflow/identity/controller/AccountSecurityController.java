package com.payflow.identity.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.identity.service.EmailVerificationService;
import com.payflow.identity.service.MfaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Account security", description = "Two-factor authentication and email verification")
public class AccountSecurityController {

    private final MfaService mfa;
    private final EmailVerificationService emailVerification;

    public AccountSecurityController(MfaService mfa, EmailVerificationService emailVerification) {
        this.mfa = mfa;
        this.emailVerification = emailVerification;
    }

    public record PasswordRequest(@NotBlank @Size(max = 128) String password) {
        @Override
        public String toString() { return "PasswordRequest[password=[redacted]]"; }
    }

    public record CodeRequest(@NotBlank @Size(max = 20) String code) {
    }

    public record DisableRequest(@NotBlank @Size(max = 128) String password, @Size(max = 20) String code) {
        @Override
        public String toString() { return "DisableRequest[password=[redacted]]"; }
    }

    public record TokenRequest(@NotBlank @Size(max = 100) String token) {
    }

    @PostMapping("/mfa/setup")
    @Operation(summary = "Start two-factor setup: returns the authenticator secret (needs the password)")
    public ApiResponse<MfaService.Setup> setup(@Valid @RequestBody PasswordRequest request) {
        return ApiResponse.of(mfa.setup(CurrentPrincipal.get(), request.password()), CorrelationIdContext.get());
    }

    @PostMapping("/mfa/enable")
    @Operation(summary = "Confirm two-factor setup with a code; returns single-use recovery codes")
    public ApiResponse<Map<String, List<String>>> enable(@Valid @RequestBody CodeRequest request) {
        return ApiResponse.of(Map.of("recoveryCodes", mfa.enable(CurrentPrincipal.get(), request.code())),
                CorrelationIdContext.get());
    }

    @PostMapping("/mfa/disable")
    @Operation(summary = "Turn two-factor authentication off (needs the password and a code)")
    public ApiResponse<Map<String, Boolean>> disable(@Valid @RequestBody DisableRequest request) {
        mfa.disable(CurrentPrincipal.get(), request.password(), request.code());
        return ApiResponse.of(Map.of("mfaEnabled", false), CorrelationIdContext.get());
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Confirm an email address with the token from the email")
    public ApiResponse<Map<String, Boolean>> verifyEmail(@Valid @RequestBody TokenRequest request) {
        emailVerification.verify(request.token());
        return ApiResponse.of(Map.of("emailVerified", true), CorrelationIdContext.get());
    }

    @PostMapping("/verify-email/resend")
    @Operation(summary = "Send the verification email again")
    public ApiResponse<Map<String, Boolean>> resend() {
        emailVerification.resend(CurrentPrincipal.get());
        return ApiResponse.of(Map.of("sent", true), CorrelationIdContext.get());
    }
}
