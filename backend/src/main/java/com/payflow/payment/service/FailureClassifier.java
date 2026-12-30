package com.payflow.payment.service;

import java.util.List;
import java.util.Locale;

/**
 * Decides whether a declined attempt is worth repeating at another gateway. Only failures on the gateway's or
 * bank's side qualify (technical errors, timeouts, an unavailable issuer): another gateway may well get through.
 * Failures caused by the customer or their account (wrong PIN or OTP, insufficient funds, a blocked card, the
 * customer cancelling) would fail everywhere, so those are left to the customer. Anything not recognised counts
 * as not retryable, so an unknown code never moves a customer without reason.
 */
public final class FailureClassifier {

    /** Customer- or account-side causes. Checked first: they win over a generic word like "bank" or "gateway". */
    private static final List<String> CUSTOMER_SIDE = List.of(
            "insufficient", "not enough balance", "balance", "incorrect", "invalid_pin", "invalid pin", "wrong pin",
            "pin", "otp", "cvc", "cvv", "cancel", "user_dropped", "dropped", "abandon", "declined_by_customer",
            "blocked", "card_expired", "expired card", "expired_card", "limit", "fraud", "risk", "restricted",
            "lost", "stolen", "not permitted", "do not honor", "do_not_honor", "authentication_failed",
            "3d secure", "3ds", "invalid_card", "invalid card", "invalid_vpa", "invalid vpa", "vpa");

    /** Gateway- or bank-side causes that another gateway may not have. */
    private static final List<String> GATEWAY_SIDE = List.of(
            "technical", "gateway_error", "gateway error", "server_error", "server error", "internal",
            "timed_out", "timed out", "timeout", "time out", "unavailable", "bank_down", "bank down", "downtime",
            "acquirer", "issuer unavailable", "issuer_unavailable", "network", "unreachable", "connection",
            "service unavailable", "try again later", "temporarily", "not supported", "unsupported", "error at bank",
            "bank_error", "bank error", "processing error", "system error", "gateway_unreachable");

    private FailureClassifier() {
    }

    public static boolean worthAnotherGateway(String failureCode, String failureMessage) {
        String text = ((failureCode == null ? "" : failureCode) + " " + (failureMessage == null ? "" : failureMessage))
                .toLowerCase(Locale.ROOT);
        if (text.isBlank()) {
            return false;
        }
        for (String word : CUSTOMER_SIDE) {
            if (text.contains(word)) {
                return false;
            }
        }
        for (String word : GATEWAY_SIDE) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
