package com.payflow.identity.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.crypto.SecretCipher;
import com.payflow.common.json.Json;
import com.payflow.identity.domain.User;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/** Checks a second-factor code: a TOTP code from the authenticator app, or a single-use recovery code. */
@Component
public class MfaVerifier {

    private final SecretCipher cipher;
    private final Clock clock;

    public MfaVerifier(SecretCipher cipher, Clock clock) {
        this.cipher = cipher;
        this.clock = clock;
    }

    static String cipherContext(User user) {
        return "totp:" + user.getId();
    }

    String secretOf(User user) {
        return cipher.decrypt(user.getTotpSecretCiphertext(), cipherContext(user));
    }

    /** True when the code is valid; consumes it (TOTP step or recovery code) so it cannot be used again. */
    public boolean verifyAndConsume(User user, String code) {
        if (!user.isMfaEnabled() || code == null || code.isBlank()) {
            return false;
        }
        OptionalLong step = Totp.verify(secretOf(user), code, clock.instant().getEpochSecond(), user.getTotpLastStep());
        if (step.isPresent()) {
            user.setTotpLastStep(step.getAsLong());
            return true;
        }
        return consumeRecoveryCode(user, code);
    }

    private boolean consumeRecoveryCode(User user, String code) {
        if (user.getRecoveryCodeHashes() == null) {
            return false;
        }
        String normalized = code.replaceAll("[\\s-]", "").toLowerCase(Locale.ROOT);
        if (normalized.length() != 10) {
            return false;
        }
        List<String> hashes = new ArrayList<>(Json.read(user.getRecoveryCodeHashes(), new TypeReference<List<String>>() {
        }));
        String hash = Hashing.sha256Hex(normalized);
        if (!hashes.remove(hash)) {
            return false;
        }
        user.setRecoveryCodeHashes(Json.write(hashes));
        return true;
    }
}
