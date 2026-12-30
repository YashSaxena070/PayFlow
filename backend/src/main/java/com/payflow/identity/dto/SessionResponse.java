package com.payflow.identity.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Who is signed in, for which merchant, and what they may do there. */
public record SessionResponse(
        UserView user,
        MerchantView merchant,
        String role,
        List<String> permissions,
        List<MembershipView> memberships,
        String environment
) {
    public record UserView(UUID id, String email, String fullName, Instant lastLoginAt, boolean emailVerified,
                           boolean emailVerificationRequired, boolean mfaEnabled) {
    }

    public record MerchantView(UUID id, String name, String brandColor) {
    }

    public record MembershipView(UUID merchantId, String merchantName, String role) {
    }
}
