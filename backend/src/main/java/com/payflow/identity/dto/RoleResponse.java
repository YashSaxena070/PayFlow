package com.payflow.identity.dto;

import java.util.List;

public record RoleResponse(String id, String label, String description, List<String> permissions) {
}
