package com.payflow.identity.dto;

import com.payflow.identity.domain.ApiCredential;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ApiKeyResponse(
        UUID id,
        String name,
        String prefix,
        List<String> scopes,
        String status,
        Instant createdAt,
        Instant lastUsedAt,
        Instant expiresAt,
        Instant revokedAt
) {
    public static ApiKeyResponse from(ApiCredential key, Instant now) {
        return new ApiKeyResponse(key.getId(), key.getName(), key.getKeyPrefix(), List.copyOf(key.scopeSet()),
                key.status(now), key.getCreatedAt(), key.getLastUsedAt(), key.getExpiresAt(), key.getRevokedAt());
    }
}
