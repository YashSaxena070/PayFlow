package com.payflow.reconciliation.dto;

import com.payflow.reconciliation.domain.CaseResolution;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ResolveCaseRequest(
        /** MARK_SUCCEEDED, MARK_FAILED or DISMISS; which ones apply depends on the case type. */
        @NotNull CaseResolution resolution,
        @Size(max = 500) String reason
) {
}
