package com.payflow.provider.domain;

import com.payflow.common.error.PayflowException;

import java.util.List;
import java.util.Locale;

/** Payment method families FluxPay routes on. The customer picks the exact instrument on the gateway page. */
public final class PaymentMethods {

    public static final String CARD = "CARD";
    public static final String UPI = "UPI";
    public static final String NETBANKING = "NETBANKING";
    public static final String WALLET = "WALLET";
    public static final String PAYLATER = "PAYLATER";
    public static final String BANK_TRANSFER = "BANK_TRANSFER";

    public static final List<String> ALL = List.of(CARD, UPI, NETBANKING, WALLET, PAYLATER, BANK_TRANSFER);

    private PaymentMethods() {
    }

    /** Upper-cases and validates a method family; null or blank means "let the customer choose". */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String method = value.strip().toUpperCase(Locale.ROOT);
        if (!ALL.contains(method)) {
            throw PayflowException.validation("payment_method must be one of " + String.join(", ", ALL));
        }
        return method;
    }
}
