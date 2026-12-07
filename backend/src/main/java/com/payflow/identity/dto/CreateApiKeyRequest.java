package com.payflow.identity.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateApiKeyRequest(
        @NotBlank @Size(max = 100) String name,
        List<String> scopes,
        @Min(1) @Max(3650) Integer expiresInDays
) {
}
