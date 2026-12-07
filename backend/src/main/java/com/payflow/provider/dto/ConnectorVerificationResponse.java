package com.payflow.provider.dto;

import java.time.Instant;

public record ConnectorVerificationResponse(String code, boolean valid, String message, String mode,
                                            String credentialSource, long latencyMs, Instant checkedAt) {
}
