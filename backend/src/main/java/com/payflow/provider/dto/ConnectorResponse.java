package com.payflow.provider.dto;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ConnectorResponse(
        UUID id,
        String code,
        String displayName,
        String integration,
        String nextActionType,
        boolean enabled,
        int priority,
        int weight,
        String mode,
        String credentialSource,
        boolean configured,
        boolean usable,
        String unavailableReason,
        String credentialsHint,
        List<FieldView> credentialFields,
        boolean modeFromCredentials,
        Set<String> currencies,
        Set<String> methods,
        Set<String> requiredCustomerFields,
        String webhookUrl,
        boolean webhookSigningConfigured,
        List<String> webhookEvents,
        String docsUrl,
        CircuitView circuit,
        Instant updatedAt
) {
    /** value is only returned for non-secret fields the merchant stored; secrets report only whether they are set. */
    public record FieldView(String key, String label, boolean secret, boolean required, String placeholder, String help,
                            boolean set, String value) {
    }

    public record CircuitView(String state, Float failureRate, int recentCalls) {
    }
}
