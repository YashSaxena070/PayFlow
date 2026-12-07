package com.payflow.provider.service;

import java.util.Locale;
import java.util.Set;

/**
 * Recognizes credential values that are obviously not real: blanks and the template values shipped in earlier
 * example env files. Such values leave a gateway "not configured" instead of producing failing API calls.
 */
public final class CredentialValues {

    private static final Set<String> TEMPLATE_VALUES = Set.of(
            "whsec_test_stripe_secret_12345", "whsec_test_razorpay_secret_12345", "test_payu_merchant_key",
            "test_payu_merchant_salt", "test_payu_salt", "payflowmerchant",
            "44782ece0522e02c8d683bd34296a4e6fe5df46e", "sk_test_", "rzp_test_", "whsec_");
    private static final String[] TEMPLATE_MARKERS = {"dummy", "placeholder", "your_", "your-", "changeme",
            "change_me", "replace_me", "replace-me", "xxxxx", "<"};

    private CredentialValues() {
    }

    public static boolean isPlaceholder(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String lower = value.strip().toLowerCase(Locale.ROOT);
        if (TEMPLATE_VALUES.contains(lower)) {
            return true;
        }
        for (String marker : TEMPLATE_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** Shows enough of a secret to recognize it: {@code sk_test_51Ab…9xYz}. */
    public static String mask(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.strip();
        if (v.length() <= 10) {
            return "…" + v.substring(Math.max(0, v.length() - 2));
        }
        int head = Math.min(12, v.length() / 3);
        return v.substring(0, head) + "…" + v.substring(v.length() - 4);
    }
}
