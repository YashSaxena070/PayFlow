package com.payflow.checkout.controller;

import com.payflow.checkout.dto.CheckoutSessionResponse;
import com.payflow.checkout.dto.RetryRequest;
import com.payflow.checkout.service.CheckoutService;
import com.payflow.common.dto.ApiResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Public endpoints of the hosted payment page. They authenticate with the checkout link's client secret
 * ({@code X-Client-Secret}) or the signed token FluxPay adds when the gateway sends the customer back
 * ({@code X-Return-Token}).
 */
@RestController
@RequestMapping("/api/v1/checkout")
@Tag(name = "Hosted checkout")
public class CheckoutController {

    public static final String CLIENT_SECRET_HEADER = "X-Client-Secret";
    public static final String RETURN_TOKEN_HEADER = "X-Return-Token";

    private final CheckoutService checkout;

    public CheckoutController(CheckoutService checkout) {
        this.checkout = checkout;
    }

    @GetMapping("/sessions/{paymentId}")
    @Operation(summary = "Payment page data")
    public ApiResponse<CheckoutSessionResponse> session(@PathVariable UUID paymentId,
                                                        @RequestHeader(name = CLIENT_SECRET_HEADER, required = false) String secret,
                                                        @RequestHeader(name = RETURN_TOKEN_HEADER, required = false) String token) {
        return ApiResponse.of(checkout.session(paymentId, secret, token), CorrelationIdContext.get());
    }

    @PostMapping("/sessions/{paymentId}/refresh")
    @Operation(summary = "Ask the gateway for the latest status")
    public ApiResponse<CheckoutSessionResponse> refresh(@PathVariable UUID paymentId,
                                                        @RequestHeader(name = CLIENT_SECRET_HEADER, required = false) String secret,
                                                        @RequestHeader(name = RETURN_TOKEN_HEADER, required = false) String token) {
        return ApiResponse.of(checkout.refresh(paymentId, secret, token), CorrelationIdContext.get());
    }

    @PostMapping("/sessions/{paymentId}/retry")
    @Operation(summary = "Start a new attempt, preferring a gateway not tried yet")
    public ApiResponse<CheckoutSessionResponse> retry(@PathVariable UUID paymentId,
                                                      @RequestHeader(name = CLIENT_SECRET_HEADER, required = false) String secret,
                                                      @RequestHeader(name = RETURN_TOKEN_HEADER, required = false) String token,
                                                      @RequestBody(required = false) RetryRequest request) {
        return ApiResponse.of(checkout.retry(paymentId, secret, token, request == null ? null : request.paymentMethod()),
                CorrelationIdContext.get());
    }

    @PostMapping("/sessions/{paymentId}/cancel")
    @Operation(summary = "The customer abandons the payment")
    public ApiResponse<CheckoutSessionResponse> cancel(@PathVariable UUID paymentId,
                                                       @RequestHeader(name = CLIENT_SECRET_HEADER, required = false) String secret,
                                                       @RequestHeader(name = RETURN_TOKEN_HEADER, required = false) String token) {
        return ApiResponse.of(checkout.cancel(paymentId, secret, token), CorrelationIdContext.get());
    }

    /** Gateways send the customer's browser here (GET redirect or form POST) after the payment page. */
    @RequestMapping(value = "/return/{paymentId}/{attemptId}", method = {RequestMethod.GET, RequestMethod.POST})
    @Operation(summary = "Gateway return URL", hidden = true)
    public ResponseEntity<Void> gatewayReturn(@PathVariable UUID paymentId, @PathVariable UUID attemptId,
                                              @RequestParam(name = "rt", required = false) String returnToken,
                                              HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!key.equals("rt") && !key.equals("cancelled") && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        String location = checkout.handleReturn(paymentId, attemptId, returnToken, params);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, location)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }
}
