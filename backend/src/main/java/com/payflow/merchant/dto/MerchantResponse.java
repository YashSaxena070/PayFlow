package com.payflow.merchant.dto;

import com.payflow.merchant.domain.Merchant;

import java.time.Instant;
import java.util.UUID;

public record MerchantResponse(
        UUID id,
        String name,
        String status,
        String supportEmail,
        String websiteUrl,
        String defaultReturnUrl,
        String countryCode,
        String brandColor,
        String environment,
        Instant createdAt,
        Instant updatedAt
) {
    public static MerchantResponse from(Merchant m, String environment) {
        return new MerchantResponse(m.getId(), m.getName(), m.getStatus(), m.getSupportEmail(), m.getWebsiteUrl(),
                m.getDefaultReturnUrl(), m.getCountryCode(), m.getBrandColor(), environment, m.getCreatedAt(),
                m.getUpdatedAt());
    }
}
