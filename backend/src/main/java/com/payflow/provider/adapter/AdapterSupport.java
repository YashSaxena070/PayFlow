package com.payflow.provider.adapter;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** Small helpers shared by the gateway adapters. */
public final class AdapterSupport {

    private AdapterSupport() {
    }

    /** UUID without dashes (32 hex characters), for gateways with short reference limits. */
    public static String compact(UUID id) {
        return id.toString().replace("-", "");
    }

    public static UUID uuidOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        String text = value.asText();
        return text.isBlank() ? null : text;
    }

    /** Follows a dotted path such as {@code data.object.id}. */
    public static JsonNode path(JsonNode node, String dottedPath) {
        JsonNode current = node;
        for (String part : dottedPath.split("\\.")) {
            if (current == null || current.isMissingNode() || current.isNull()) {
                return null;
            }
            current = current.get(part);
        }
        return current == null || current.isMissingNode() || current.isNull() ? null : current;
    }

    public static String textAt(JsonNode node, String dottedPath) {
        JsonNode value = path(node, dottedPath);
        if (value == null || !value.isValueNode()) {
            return null;
        }
        String text = value.asText();
        return text.isBlank() ? null : text;
    }

    public static Long longOrNull(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || value.isMissingNode() ? null : value.asLong();
    }

    public static String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    public static Instant clamp(Instant value, Instant min, Instant max) {
        if (value == null || value.isBefore(min)) {
            return min;
        }
        return value.isAfter(max) ? max : value;
    }

    /** Removes control characters and characters that break gateway hash formats, then truncates. */
    public static String clean(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}|]", " ").strip();
        return cleaned.length() > maxLength ? cleaned.substring(0, maxLength) : cleaned;
    }

    /** Maps gateway specific method names onto FluxPay's method families. */
    public static String methodFamily(String raw) {
        if (raw == null) {
            return null;
        }
        String m = raw.toLowerCase(Locale.ROOT);
        if (m.contains("upi")) return "UPI";
        if (m.contains("netbanking") || m.equals("nb") || m.contains("net_banking")) return "NETBANKING";
        if (m.contains("wallet") || m.contains("apple") || m.contains("google") || m.contains("paypal")
                || m.equals("link") || m.equals("app") || m.contains("paytm") || m.contains("phonepe")) return "WALLET";
        if (m.contains("paylater") || m.contains("klarna") || m.contains("afterpay") || m.contains("affirm")
                || m.contains("emi") || m.contains("cardless")) return "PAYLATER";
        if (m.contains("bank") || m.contains("sepa") || m.contains("ach") || m.contains("ideal")
                || m.contains("transfer")) return "BANK_TRANSFER";
        if (m.contains("card") || m.equals("cc") || m.equals("dc") || m.equals("scheme") || m.contains("credit")
                || m.contains("debit") || m.equals("visa") || m.equals("mc") || m.equals("amex")) return "CARD";
        return m.toUpperCase(Locale.ROOT);
    }
}
