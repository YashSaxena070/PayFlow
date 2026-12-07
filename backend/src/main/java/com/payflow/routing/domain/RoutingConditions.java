package com.payflow.routing.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.payflow.common.money.Money;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * When a routing rule applies. Every condition that is set must hold; an empty condition set matches every
 * payment. Amounts are in minor units of the payment currency.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RoutingConditions(
        List<String> currencies,
        List<String> paymentMethods,
        Long minAmount,
        Long maxAmount,
        Map<String, String> metadata
) {
    public static final RoutingConditions ANY = new RoutingConditions(List.of(), List.of(), null, null, Map.of());

    public RoutingConditions {
        currencies = currencies == null ? List.of() : List.copyOf(currencies);
        paymentMethods = paymentMethods == null ? List.of() : List.copyOf(paymentMethods);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public boolean matches(long amountMinor, String currency, String paymentMethod, Map<String, String> paymentMetadata) {
        if (!currencies.isEmpty() && !currencies.contains(currency)) {
            return false;
        }
        if (!paymentMethods.isEmpty() && (paymentMethod == null || !paymentMethods.contains(paymentMethod))) {
            return false;
        }
        if (minAmount != null && amountMinor < minAmount) {
            return false;
        }
        if (maxAmount != null && amountMinor > maxAmount) {
            return false;
        }
        for (Map.Entry<String, String> entry : metadata.entrySet()) {
            String actual = paymentMetadata == null ? null : paymentMetadata.get(entry.getKey());
            if (!entry.getValue().equals(actual)) {
                return false;
            }
        }
        return true;
    }

    /** Human readable summary, e.g. "currency INR · method UPI · amount ≥ 500.00". */
    public String describe() {
        List<String> parts = new ArrayList<>();
        if (!currencies.isEmpty()) parts.add("currency " + String.join("/", currencies));
        if (!paymentMethods.isEmpty()) parts.add("method " + String.join("/", paymentMethods));
        String unit = currencies.size() == 1 ? currencies.get(0) : null;
        if (minAmount != null) parts.add("amount ≥ " + amount(minAmount, unit));
        if (maxAmount != null) parts.add("amount ≤ " + amount(maxAmount, unit));
        metadata.forEach((k, v) -> parts.add(k + " = " + v));
        return parts.isEmpty() ? "every payment" : String.join(" · ", parts);
    }

    private static String amount(long minor, String currency) {
        return currency == null ? minor + " (minor units)" : Money.toMajorString(minor, currency) + " " + currency;
    }
}
