package com.payflow.outbox.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Event types FluxPay emits to merchant webhook endpoints and the event stream. */
public final class EventTypes {

    public static final String PAYMENT_CREATED = "payment.created";
    public static final String PAYMENT_REQUIRES_ACTION = "payment.requires_action";
    public static final String PAYMENT_PROCESSING = "payment.processing";
    public static final String PAYMENT_SUCCEEDED = "payment.succeeded";
    public static final String PAYMENT_FAILED = "payment.failed";
    public static final String PAYMENT_ATTEMPT_FAILED = "payment.attempt_failed";
    public static final String PAYMENT_CANCELLED = "payment.cancelled";
    public static final String PAYMENT_EXPIRED = "payment.expired";
    public static final String REFUND_CREATED = "refund.created";
    public static final String REFUND_SUCCEEDED = "refund.succeeded";
    public static final String REFUND_FAILED = "refund.failed";
    public static final String RECONCILIATION_CASE_OPENED = "reconciliation.case_opened";
    public static final String RECONCILIATION_CASE_RESOLVED = "reconciliation.case_resolved";
    /** Sent only by the "send test event" action. */
    public static final String PING = "webhook.ping";

    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();

    static {
        DESCRIPTIONS.put(PAYMENT_CREATED, "A payment was created and routed to a gateway.");
        DESCRIPTIONS.put(PAYMENT_REQUIRES_ACTION, "The payment is waiting for the customer to complete it.");
        DESCRIPTIONS.put(PAYMENT_PROCESSING, "The customer finished; the gateway is confirming the payment.");
        DESCRIPTIONS.put(PAYMENT_SUCCEEDED, "Money was captured. Fulfil the order.");
        DESCRIPTIONS.put(PAYMENT_FAILED, "The payment failed and will not be retried automatically.");
        DESCRIPTIONS.put(PAYMENT_ATTEMPT_FAILED, "One attempt was declined; the customer can try again.");
        DESCRIPTIONS.put(PAYMENT_CANCELLED, "The payment was cancelled before it was paid.");
        DESCRIPTIONS.put(PAYMENT_EXPIRED, "The customer did not pay before the payment expired.");
        DESCRIPTIONS.put(REFUND_CREATED, "A refund was requested.");
        DESCRIPTIONS.put(REFUND_SUCCEEDED, "The gateway confirmed the refund.");
        DESCRIPTIONS.put(REFUND_FAILED, "The gateway rejected the refund.");
        DESCRIPTIONS.put(RECONCILIATION_CASE_OPENED, "FluxPay found something that needs an operator's review.");
        DESCRIPTIONS.put(RECONCILIATION_CASE_RESOLVED, "A reconciliation case was closed.");
    }

    public static final List<String> ALL = List.copyOf(DESCRIPTIONS.keySet());

    public static Map<String, String> descriptions() {
        return Map.copyOf(DESCRIPTIONS);
    }

    public static String describe(String type) {
        return PING.equals(type) ? "Test event sent from the dashboard." : DESCRIPTIONS.get(type);
    }

    private EventTypes() {
    }
}
