package com.payflow.notification.service;

import com.payflow.common.crypto.Hashing;

/**
 * Signs outgoing webhooks. The {@code FluxPay-Signature} header is {@code t=<unix seconds>,v1=<hex>} where the hex
 * value is HMAC-SHA256 of {@code "<t>.<raw body>"} keyed with the endpoint's signing secret. Receivers recompute it
 * over the raw request body, compare in constant time and reject timestamps older than a few minutes.
 */
public final class WebhookSigner {

    public static final String HEADER = "FluxPay-Signature";
    /** How old a signed timestamp may be before {@link #verify} rejects it. */
    public static final long DEFAULT_TOLERANCE_SECONDS = 300;

    private WebhookSigner() {
    }

    public static String header(String secret, long timestamp, String body) {
        return "t=" + timestamp + ",v1=" + Hashing.hmacSha256Hex(secret, timestamp + "." + body);
    }

    /** Reference implementation of the receiver-side check, used by tests and documented for merchants. */
    public static boolean verify(String secret, String header, String body, long nowSeconds, long toleranceSeconds) {
        if (header == null || secret == null || body == null) {
            return false;
        }
        Long timestamp = null;
        boolean matched = false;
        for (String part : header.split(",")) {
            String[] kv = part.strip().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if (kv[0].equals("t")) {
                try {
                    timestamp = Long.parseLong(kv[1]);
                } catch (NumberFormatException e) {
                    return false;
                }
            }
        }
        if (timestamp == null || Math.abs(nowSeconds - timestamp) > toleranceSeconds) {
            return false;
        }
        String expected = Hashing.hmacSha256Hex(secret, timestamp + "." + body);
        for (String part : header.split(",")) {
            String[] kv = part.strip().split("=", 2);
            if (kv.length == 2 && kv[0].equals("v1") && Hashing.constantTimeEquals(expected, kv[1])) {
                matched = true;
            }
        }
        return matched;
    }
}
