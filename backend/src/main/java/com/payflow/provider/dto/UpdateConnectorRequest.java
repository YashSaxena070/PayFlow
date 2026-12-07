package com.payflow.provider.dto;

import com.payflow.provider.domain.ConnectorMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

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
        Map<String, String> credentials
) {
}
