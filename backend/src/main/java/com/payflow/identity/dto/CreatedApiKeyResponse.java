package com.payflow.identity.dto;

/** The secret is returned only once, when the key is created. */
public record CreatedApiKeyResponse(ApiKeyResponse key, String secret) {
}
