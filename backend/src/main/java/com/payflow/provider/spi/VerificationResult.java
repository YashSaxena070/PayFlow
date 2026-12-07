package com.payflow.provider.spi;

public record VerificationResult(boolean valid, String message) {

    public static VerificationResult ok(String message) {
        return new VerificationResult(true, message);
    }

    public static VerificationResult failed(String message) {
        return new VerificationResult(false, message);
    }
}
