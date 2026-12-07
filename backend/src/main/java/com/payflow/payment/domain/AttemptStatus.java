package com.payflow.payment.domain;

/**
 * Lifecycle of one try at one gateway. ERROR means the gateway could not start the payment, so the customer
 * never saw it and no money can have moved.
 */
public enum AttemptStatus {
    INITIATING, REQUIRES_ACTION, PROCESSING, SUCCEEDED, FAILED, CANCELLED, EXPIRED, ERROR;

    public boolean isActive() {
        return this == INITIATING || this == REQUIRES_ACTION || this == PROCESSING;
    }

    public boolean isFinal() {
        return !isActive();
    }
}
