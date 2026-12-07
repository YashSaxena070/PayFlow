package com.payflow.common.money;

import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Locale;

/** Conversions between minor units (what the API stores) and decimal major units (what some gateways expect). */
public final class Money {

    /** Largest single payment accepted, in minor units (10 billion). */
    public static final long MAX_AMOUNT_MINOR = 10_000_000_000L;

    private Money() {
    }

    public static String normalizeCurrency(String code) {
        if (code == null || !code.strip().matches("[A-Za-z]{3}")) {
            throw new PayflowException(ErrorCode.VALIDATION_ERROR, "currency must be a 3 letter ISO 4217 code");
        }
        String upper = code.strip().toUpperCase(Locale.ROOT);
        try {
            Currency.getInstance(upper);
        } catch (IllegalArgumentException e) {
            throw new PayflowException(ErrorCode.VALIDATION_ERROR, "Unknown currency " + upper);
        }
        return upper;
    }

    public static int fractionDigits(String currency) {
        int digits = Currency.getInstance(currency).getDefaultFractionDigits();
        return Math.max(digits, 0);
    }

    public static BigDecimal toMajor(long minor, String currency) {
        return BigDecimal.valueOf(minor).movePointLeft(fractionDigits(currency));
    }

    /** Decimal string with exactly the currency's number of fraction digits, for example {@code 10.50}. */
    public static String toMajorString(long minor, String currency) {
        return toMajor(minor, currency).setScale(fractionDigits(currency), RoundingMode.UNNECESSARY).toPlainString();
    }

    public static long toMinor(BigDecimal major, String currency) {
        return major.movePointRight(fractionDigits(currency)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
