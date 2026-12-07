package com.payflow.reconciliation.domain;

public enum CaseResolution {
    /** Operator confirmed with the gateway that the money was captured. */
    MARK_SUCCEEDED,
    /** Operator confirmed with the gateway that no money moved. */
    MARK_FAILED,
    /** Reviewed; nothing to change. */
    DISMISS,
    /** The underlying problem cleared on its own (e.g. the gateway finally confirmed the payment). */
    AUTO_RESOLVED
}
