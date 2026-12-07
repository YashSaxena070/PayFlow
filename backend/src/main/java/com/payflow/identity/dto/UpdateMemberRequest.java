package com.payflow.identity.dto;

import com.payflow.identity.domain.Role;
import jakarta.validation.constraints.NotNull;

public record UpdateMemberRequest(@NotNull Role role) {
}
