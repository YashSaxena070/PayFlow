package com.payflow.payment.domain;

/**
 * Lifecycle of a payment.
 * <ul>
 *   <li>CREATED: stored, no gateway attempt started yet</li>
 *   <li>REQUIRES_ACTION: the customer has to complete the gateway's next action (redirect, SDK, form)</li>
 *   <li>PROCESSING: the gateway has the payment and is confirming it (e.g. pending UPI)</li>
 *   <li>SUCCEEDED: money captured. Never downgraded; refunds are tracked separately</li>
 *   <li>FAILED, CANCELLED, EXPIRED: no money moved. A late gateway success still moves these to SUCCEEDED</li>
 * </ul>
 */
public enum PaymentStatus {
    CREATED, REQUIRES_ACTION, PROCESSING, SUCCEEDED, FAILED, CANCELLED, EXPIRED;

    public boolean isOpen() {
        return this == CREATED || this == REQUIRES_ACTION || this == PROCESSING;
    }

    public boolean isFinal() {
        return !isOpen();
    }
}
