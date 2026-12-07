package com.payflow.provider.spi;

/** How the customer completes the payment after FluxPay creates it at the gateway. */
public enum NextActionType {
    /** Send the customer's browser to {@code url}. */
    REDIRECT,
    /** Open the gateway's JavaScript checkout ({@code sdk}) with {@code params}. */
    SDK,
    /** Auto-submit an HTML form with {@code fields} to {@code url} (POST). */
    FORM_POST
}
