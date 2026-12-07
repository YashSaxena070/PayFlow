package com.payflow.refund.domain;

public enum RefundStatus {
    /** Accepted by FluxPay; the gateway has not confirmed it yet. */
    PENDING,
    SUCCEEDED,
    FAILED
}
