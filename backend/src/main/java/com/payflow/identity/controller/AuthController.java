package com.payflow.identity.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.dto.AuthResponse;
import com.payflow.identity.dto.ChangePasswordRequest;
import com.payflow.identity.dto.LoginRequest;
import com.payflow.identity.dto.RegisterRequest;
import com.payflow.identity.dto.SessionResponse;
import com.payflow.identity.dto.SwitchMerchantRequest;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.identity.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in to the dashboard and receive a session token")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.of(authService.login(request), CorrelationIdContext.get());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a merchant account and its first admin user")
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.of(authService.register(request), CorrelationIdContext.get());
    }

    @GetMapping("/me")
    @Operation(summary = "Current user, merchant, role and permissions")
    public ApiResponse<SessionResponse> me() {
        return ApiResponse.of(authService.session(CurrentPrincipal.requireUser()), CorrelationIdContext.get());
    }

    @PostMapping("/switch-merchant")
    @Operation(summary = "Switch to another merchant the user belongs to")
    public ApiResponse<AuthResponse> switchMerchant(@Valid @RequestBody SwitchMerchantRequest request) {
        return ApiResponse.of(authService.switchMerchant(CurrentPrincipal.requireUser(), request.merchantId()),
                CorrelationIdContext.get());
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change password; other sessions are signed out")
    public ApiResponse<AuthResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.of(authService.changePassword(CurrentPrincipal.requireUser(), request),
                CorrelationIdContext.get());
    }
}
