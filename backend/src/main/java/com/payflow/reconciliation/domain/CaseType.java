package com.payflow.reconciliation.domain;

import java.util.List;

import static com.payflow.reconciliation.domain.CaseResolution.DISMISS;
import static com.payflow.reconciliation.domain.CaseResolution.MARK_FAILED;
import static com.payflow.reconciliation.domain.CaseResolution.MARK_SUCCEEDED;

public enum CaseType {
    /** An attempt stayed in processing far longer than the gateway normally takes. Polling continues. */
    STALE_ATTEMPT("Payment stuck in processing", List.of(MARK_SUCCEEDED, MARK_FAILED, DISMISS)),
    /** A second attempt of an already paid payment also captured money; FluxPay refunds it automatically. */
    DUPLICATE_CAPTURE("Duplicate capture", List.of(DISMISS)),
    /**
     * The gateway captured a different amount or currency than the payment asked for. The payment is held in
     * processing until an operator accepts the capture or marks the payment failed.
     */
    AMOUNT_MISMATCH("Amount mismatch", List.of(MARK_SUCCEEDED, MARK_FAILED)),
    /** The gateway reports a payment as paid after FluxPay cancelled or expired it. */
    STATUS_MISMATCH("Paid after cancellation or expiry", List.of(MARK_SUCCEEDED, DISMISS)),
    /** A refund stayed pending at the gateway for too long. Polling continues. */
    REFUND_STUCK("Refund pending too long", List.of(MARK_SUCCEEDED, MARK_FAILED, DISMISS));

    private final String label;
    private final List<CaseResolution> resolutions;

    CaseType(String label, List<CaseResolution> resolutions) {
        this.label = label;
        this.resolutions = resolutions;
    }

    public String label() {
        return label;
    }

    /** What an operator may decide for a case of this type. */
    public List<CaseResolution> resolutions() {
        return resolutions;
    }
}
