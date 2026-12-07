package com.payflow.common.crypto;

import com.payflow.common.config.PayflowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Encrypts secrets at rest (gateway credentials, merchant webhook signing secrets) with AES-256-GCM.
 *
 * <p>Ciphertexts are versioned ({@code v1:}) and bound to a context string (for example
 * {@code connector:<merchantId>:stripe}) through GCM associated data, so a ciphertext copied into
 * another row does not decrypt.</p>
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
    private static final String VERSION_PREFIX = "v1:";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKey key;
    private final boolean ephemeral;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(PayflowProperties properties) {
        String configured = properties.getSecurity().getEncryptionKey();
        if (configured == null || configured.isBlank()) {
            if (!properties.getSecurity().isAllowEphemeralSecrets()) {
                throw new IllegalStateException("PAYFLOW_ENCRYPTION_KEY is not set. Generate a key with "
                        + "`openssl rand -base64 32` and provide it as an environment variable.");
            }
            byte[] generated = new byte[32];
            random.nextBytes(generated);
            this.key = new SecretKeySpec(generated, "AES");
            this.ephemeral = true;
            log.warn("PAYFLOW_ENCRYPTION_KEY is not set: using a temporary key. Gateway credentials saved in this "
                    + "process cannot be decrypted after a restart. Set PAYFLOW_ENCRYPTION_KEY to keep them.");
        } else {
            this.key = new SecretKeySpec(decodeKey(configured.strip()), "AES");
            this.ephemeral = false;
        }
    }

    static byte[] decodeKey(String value) {
        byte[] bytes = null;
        if (value.length() == 64 && value.matches("[0-9a-fA-F]+")) {
            bytes = HexFormat.of().parseHex(value);
        } else {
            try {
                bytes = Base64.getDecoder().decode(value);
            } catch (IllegalArgumentException e) {
                try {
                    bytes = Base64.getUrlDecoder().decode(value);
                } catch (IllegalArgumentException ignored) {
                    // handled below
                }
            }
        }
        if (bytes == null || bytes.length != 32) {
            throw new IllegalStateException("PAYFLOW_ENCRYPTION_KEY must encode exactly 32 bytes "
                    + "(base64 or 64 hex characters). Generate one with `openssl rand -base64 32`.");
        }
        return bytes;
    }

    public boolean isEphemeral() {
        return ephemeral;
    }

    public String encrypt(String plaintext, String context) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer buffer = ByteBuffer.allocate(iv.length + encrypted.length);
            buffer.put(iv).put(encrypted);
            return VERSION_PREFIX + Base64.getEncoder().encodeToString(buffer.array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public String decrypt(String ciphertext, String context) {
        if (ciphertext == null || !ciphertext.startsWith(VERSION_PREFIX)) {
            throw new SecretDecryptionException("Unsupported ciphertext format");
        }
        try {
            byte[] raw = Base64.getDecoder().decode(ciphertext.substring(VERSION_PREFIX.length()));
            if (raw.length <= IV_LENGTH) {
                throw new SecretDecryptionException("Ciphertext is truncated");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, raw, 0, IV_LENGTH));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] plain = cipher.doFinal(raw, IV_LENGTH, raw.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new SecretDecryptionException("Stored secret could not be decrypted. The encryption key may have changed.");
        }
    }

    public static class SecretDecryptionException extends RuntimeException {
        public SecretDecryptionException(String message) {
            super(message);
        }
    }
}
