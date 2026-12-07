package com.payflow.identity.dto;

import com.payflow.identity.domain.MerchantUser;

import java.time.Instant;
import java.util.UUID;

public record TeamMemberResponse(
        UUID id,
        UUID userId,
        String email,
        String fullName,
        String role,
        String status,
        Instant lastLoginAt,
        Instant joinedAt,
        boolean you
) {
    public static TeamMemberResponse from(MerchantUser membership, UUID currentUserId) {
        var user = membership.getUser();
        return new TeamMemberResponse(membership.getId(), user.getId(), user.getEmail(), user.getFullName(),
                membership.getRole().name(), user.getStatus().name(), user.getLastLoginAt(), membership.getCreatedAt(),
                user.getId().equals(currentUserId));
    }
}
