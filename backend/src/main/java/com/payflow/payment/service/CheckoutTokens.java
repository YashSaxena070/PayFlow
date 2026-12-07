package com.payflow.payment.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.identity.security.JwtService;
import com.payflow.payment.domain.Payment;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static com.payflow.provider.adapter.AdapterSupport.compact;

/**
 * Capability tokens for the hosted checkout.
 * <ul>
 *   <li>Client secret: lets whoever holds the checkout link view and pay one payment. Derived from the payment id
 *   with a server key so the merchant can fetch the link again; only its SHA-256 is stored and checked.</li>
 *   <li>Return token: signed (payment, attempt, expiry) carried through the gateway's return redirect, so a
 *   customer coming back from the gateway can see the result without the client secret.</li>
 * </ul>
 */
@Component
public class CheckoutTokens {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final byte[] clientSecretKey;
    private final byte[] returnKey;
    private final PayflowProperties properties;
    private final Clock clock;

    public CheckoutTokens(JwtService jwtService, PayflowProperties properties, Clock clock) {
        this.clientSecretKey = jwtService.deriveKey("checkout-client-secret");
        this.returnKey = jwtService.deriveKey("checkout-return");
        this.properties = properties;
        this.clock = clock;
    }

    public String clientSecret(UUID paymentId) {
        return "pcs_" + B64.encodeToString(Hashing.hmacSha256(clientSecretKey, paymentId.toString()));
    }

    public static String hash(String secret) {
        return Hashing.sha256Hex(secret);
    }

    public boolean verifyClientSecret(Payment payment, String presented) {
        return presented != null && payment.getClientSecretHash() != null
                && Hashing.constantTimeEquals(hash(presented.strip()), payment.getClientSecretHash());
    }

    /** The hosted checkout link, or null when the stored secret no longer matches the server key. */
    public String checkoutUrl(Payment payment) {
        String secret = clientSecret(payment.getId());
        if (!verifyClientSecret(payment, secret)) {
            return null;
        }
        return properties.getCheckoutUrl() + "/pay/" + payment.getId() + "#" + secret;
    }

    public String returnToken(UUID paymentId, UUID attemptId, Instant paymentExpiresAt) {
        Instant base = paymentExpiresAt == null || paymentExpiresAt.isBefore(clock.instant()) ? clock.instant() : paymentExpiresAt;
        long expires = base.plus(properties.getCheckout().getReturnTokenTtl()).getEpochSecond();
        String payload = compact(attemptId) + "." + expires;
        return payload + "." + sign(paymentId, payload);
    }

    /** Returns the attempt id carried by a valid, unexpired return token for this payment. */
    public Optional<UUID> verifyReturnToken(UUID paymentId, String token) {
        if (token == null) {
            return Optional.empty();
        }
        String[] parts = token.strip().split("\\.");
        if (parts.length != 3 || !parts[0].matches("[0-9a-f]{32}") || !parts[1].matches("\\d{1,12}")) {
            return Optional.empty();
        }
        String payload = parts[0] + "." + parts[1];
        if (!Hashing.constantTimeEquals(sign(paymentId, payload), parts[2])) {
            return Optional.empty();
        }
        if (Long.parseLong(parts[1]) < clock.instant().getEpochSecond()) {
            return Optional.empty();
        }
        String hex = parts[0];
        return Optional.of(new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16),
                Long.parseUnsignedLong(hex.substring(16), 16)));
    }

    /** Where a gateway sends the customer after paying; FluxPay checks the result and forwards to the checkout. */
    public String gatewayReturnUrl(UUID paymentId, UUID attemptId, Instant paymentExpiresAt) {
        return properties.getPublicApiUrl() + "/api/v1/checkout/return/" + paymentId + "/" + attemptId
                + "?rt=" + returnToken(paymentId, attemptId, paymentExpiresAt);
    }

    public String checkoutPageUrl(UUID paymentId, String returnToken) {
        String base = properties.getCheckoutUrl() + "/pay/" + paymentId;
        return returnToken == null ? base : base + "?rt=" + returnToken;
    }

    private String sign(UUID paymentId, String payload) {
        return B64.encodeToString(Hashing.hmacSha256(returnKey, paymentId + "|" + payload));
    }
}
