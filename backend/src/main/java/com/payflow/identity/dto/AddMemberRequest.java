package com.payflow.identity.dto;

import com.payflow.identity.domain.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AddMemberRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @Size(max = 150) String fullName,
        @NotNull Role role
) {
}
