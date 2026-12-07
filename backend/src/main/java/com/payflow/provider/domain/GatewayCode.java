package com.payflow.provider.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Gateways FluxPay integrates with. The code matches providers.code in the database. */
public enum GatewayCode {
    STRIPE("stripe"),
    RAZORPAY("razorpay"),
    CASHFREE("cashfree"),
    PAYU("payu"),
    ADYEN("adyen");

    private final String code;

    GatewayCode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static Optional<GatewayCode> find(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(g -> g.code.equals(normalized)).findFirst();
    }

    public static GatewayCode of(String code) {
        return find(code).orElseThrow(() -> new IllegalArgumentException("Unknown gateway: " + code));
    }
}
