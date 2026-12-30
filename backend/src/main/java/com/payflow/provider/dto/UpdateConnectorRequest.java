package com.payflow.provider.dto;

import com.payflow.provider.domain.ConnectorMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Partial update of a connector. Credential fields left out or blank keep their stored value, so secrets do not
 * have to be re-entered to change priority or weight.
 */
public record UpdateConnectorRequest(
        Boolean enabled,
        @Min(1) @Max(100) Integer priority,
        @Min(0) @Max(100) Integer weight,
        ConnectorMode mode,
        Map<String, String> credentials,
        // Required with credentials: the signed-in user's current password (step-up authentication).
        @Size(max = 128) String currentPassword,
        // Required with credentials when two-factor authentication is on.
        @Size(max = 20) String otp
) {
    @Override
    public String toString() {
        return "UpdateConnectorRequest[enabled=" + enabled + ", priority=" + priority + ", weight=" + weight
                + ", mode=" + mode + ", credentials=" + (credentials == null ? null : credentials.keySet())
                + ", currentPassword=[redacted]]";
    }
}
