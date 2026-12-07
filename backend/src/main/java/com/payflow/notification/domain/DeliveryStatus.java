package com.payflow.notification.domain;

public enum DeliveryStatus {
    /** Waiting for its next attempt. */
    PENDING,
    /** The endpoint answered with a 2xx status. */
    SUCCEEDED,
    /** Gave up: every retry failed, or the endpoint was disabled. Can be retried by hand. */
    FAILED
}
