package com.payflow.common.error;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "The request was invalid or malformed"),
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Validation failed for one or more fields"),
    IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "An Idempotency-Key header is required for this request"),

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication credentials are missing or invalid"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    WEBHOOK_SIGNATURE_INVALID(HttpStatus.UNAUTHORIZED, "Webhook signature verification failed"),
    CHECKOUT_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "The checkout link is invalid or has expired"),

    FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have permission to perform this action"),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "This account is disabled"),
    SIGNUP_DISABLED(HttpStatus.FORBIDDEN, "Self-service sign up is disabled on this deployment"),

    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "The requested resource was not found"),

    CONFLICT(HttpStatus.CONFLICT, "The request conflicts with the current state of the resource"),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "An account with this email already exists"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "This Idempotency-Key was already used with a different request"),
    IDEMPOTENCY_IN_PROGRESS(HttpStatus.CONFLICT, "A request with this Idempotency-Key is still being processed"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "The resource was modified concurrently, retry the request"),
    STATE_TRANSITION_CONFLICT(HttpStatus.CONFLICT, "The requested change is not allowed in the current state"),

    CHECKOUT_EXPIRED(HttpStatus.GONE, "This checkout session has expired"),
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "Too many failed sign-in attempts. Try again later"),

    NO_ELIGIBLE_CONNECTOR(HttpStatus.UNPROCESSABLE_ENTITY, "No configured gateway can accept this payment"),
    CONNECTOR_NOT_CONFIGURED(HttpStatus.UNPROCESSABLE_ENTITY, "The gateway connector is not configured"),
    CONNECTOR_MODE_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY, "Live credentials are not allowed in a sandbox deployment"),
    PAYMENT_NOT_REFUNDABLE(HttpStatus.UNPROCESSABLE_ENTITY, "Payment cannot be refunded in its current state"),
    REFUND_EXCEEDS_BALANCE(HttpStatus.UNPROCESSABLE_ENTITY, "Refund amount exceeds the refundable balance"),
    PAYMENT_NOT_RETRYABLE(HttpStatus.UNPROCESSABLE_ENTITY, "Payment cannot be retried in its current state"),
    MAX_ATTEMPTS_REACHED(HttpStatus.UNPROCESSABLE_ENTITY, "The maximum number of attempts for this payment was reached"),
    LAST_ADMIN(HttpStatus.UNPROCESSABLE_ENTITY, "A merchant must keep at least one admin"),
    PASSWORD_POLICY(HttpStatus.UNPROCESSABLE_ENTITY, "Password does not meet the password policy"),
    PASSWORD_CONFIRMATION_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "Enter your current password to change gateway credentials"),
    PASSWORD_CONFIRMATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY, "The password you entered is incorrect"),
    MFA_CODE_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "Enter the 6-digit code from your authenticator app"),
    MFA_CODE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "The authentication code is incorrect or has expired"),
    MFA_REQUIRED(HttpStatus.UNAUTHORIZED, "Enter the 6-digit code from your authenticator app"),
    MFA_INVALID(HttpStatus.UNAUTHORIZED, "The authentication code is incorrect or has expired"),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "Confirm your email address first: check your inbox for the link we sent"),
    EMAIL_TOKEN_INVALID(HttpStatus.BAD_REQUEST, "This link is invalid or has expired. Request a new one from your dashboard"),

    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "Request rate limit exceeded"),

    PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "The payment gateway returned an error"),
    PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The payment gateway is currently unavailable"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An internal error occurred");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
