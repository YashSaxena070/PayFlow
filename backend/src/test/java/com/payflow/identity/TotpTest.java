package com.payflow.identity;

import com.payflow.identity.service.Totp;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TotpTest {

    // RFC 6238 appendix B: the ASCII secret "12345678901234567890" (SHA-1), Base32-encoded.
    private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void matchesTheRfc6238TestVectors() {
        assertThat(new String(java.util.Base64.getEncoder().encode("12345678901234567890".getBytes(StandardCharsets.US_ASCII))))
                .isNotBlank();
        // The RFC lists 8-digit values; authenticator apps show the last 6.
        assertThat(Totp.codeAt(RFC_SECRET, 59L)).isEqualTo("287082");
        assertThat(Totp.codeAt(RFC_SECRET, 1111111109L)).isEqualTo("081804");
        assertThat(Totp.codeAt(RFC_SECRET, 1234567890L)).isEqualTo("005924");
        assertThat(Totp.codeAt(RFC_SECRET, 2000000000L)).isEqualTo("279037");
    }

    @Test
    void acceptsOneStepOfDriftAndRefusesReplays() {
        String secret = Totp.newSecret();
        long now = 1_800_000_000L;
        String code = Totp.codeAt(secret, now);
        assertThat(Totp.verify(secret, code, now, null)).isPresent();
        assertThat(Totp.verify(secret, code, now + 30, null)).isPresent();      // 30 s late
        assertThat(Totp.verify(secret, code, now + 90, null)).isEmpty();        // too late
        long step = Totp.verify(secret, code, now, null).getAsLong();
        assertThat(Totp.verify(secret, code, now, step)).isEmpty();             // same code again
        assertThat(Totp.verify(secret, "12345", now, null)).isEmpty();
        assertThat(Totp.verify(secret, "abcdef", now, null)).isEmpty();
    }
}
