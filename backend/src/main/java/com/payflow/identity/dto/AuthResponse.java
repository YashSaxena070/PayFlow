package com.payflow.identity.dto;

import java.time.Instant;

public record AuthResponse(String token, Instant expiresAt, SessionResponse session) {
}
