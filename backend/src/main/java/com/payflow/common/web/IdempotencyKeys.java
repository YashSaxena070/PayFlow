package com.payflow.common.web;

import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/** Validates the Idempotency-Key header sent with requests that create payments or refunds. */
public final class IdempotencyKeys {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    private static final Pattern VALID = Pattern.compile("[\\x21-\\x7E]{8,255}");

    private IdempotencyKeys() {
    }

    public static String require(String key) {
        if (key == null || key.isBlank()) {
            throw new PayflowException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED, HttpStatus.BAD_REQUEST,
                    "Send an Idempotency-Key header (for example a UUID) so the request can be retried safely");
        }
        String trimmed = key.strip();
        if (!VALID.matcher(trimmed).matches()) {
            throw new PayflowException(ErrorCode.VALIDATION_ERROR, HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must be 8 to 255 printable ASCII characters without spaces");
        }
        return trimmed;
    }
}
