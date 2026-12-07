package com.payflow.merchant.dto;

import jakarta.validation.constraints.Size;

/** Partial update: a null field is left unchanged, an empty string clears an optional field. */
public record UpdateMerchantRequest(
        @Size(min = 1, max = 120) String name,
        @Size(max = 255) String supportEmail,
        @Size(max = 500) String websiteUrl,
        @Size(max = 1000) String defaultReturnUrl,
        @Size(max = 2) String countryCode,
        @Size(max = 7) String brandColor
) {
}
