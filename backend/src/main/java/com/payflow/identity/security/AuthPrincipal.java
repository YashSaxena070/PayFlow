package com.payflow.identity.security;

import com.payflow.identity.domain.Role;

import java.util.Set;
import java.util.UUID;

/** The authenticated caller: a dashboard user acting within one merchant, or a merchant API key. */
public record AuthPrincipal(
        Type type,
        UUID merchantId,
        UUID userId,
        UUID apiKeyId,
        String label,
        Role role,
        Set<String> permissions
) {
    public enum Type { USER, API_KEY }

    public static AuthPrincipal user(UUID merchantId, UUID userId, String email, Role role) {
        return new AuthPrincipal(Type.USER, merchantId, userId, null, email, role, role.permissions());
    }

    public static AuthPrincipal apiKey(UUID merchantId, UUID apiKeyId, String keyPrefix, Set<String> scopes) {
        return new AuthPrincipal(Type.API_KEY, merchantId, null, apiKeyId, keyPrefix, null, Set.copyOf(scopes));
    }

    public UUID actorId() {
        return type == Type.USER ? userId : apiKeyId;
    }

    public String actorLabel() {
        return type == Type.USER ? label : "API key " + label + "…";
    }

    public boolean isUser() {
        return type == Type.USER;
    }

    public boolean has(String permission) {
        return permissions.contains(permission);
    }
}
