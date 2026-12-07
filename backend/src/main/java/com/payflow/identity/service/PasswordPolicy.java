package com.payflow.identity.service;

import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Length based password policy (NIST SP 800-63B style) with a deny list of common passwords. */
@Component
public class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 128;

    private static final Set<String> COMMON = Set.of("password", "password1", "password12", "password123",
            "password1234", "password12345", "passw0rd", "p@ssw0rd", "p@ssword1", "123456", "1234567", "12345678",
            "123456789", "1234567890", "0123456789", "12345678910", "qwerty", "qwerty123", "qwerty1234",
            "qwertyuiop", "1q2w3e4r5t", "1qaz2wsx3edc", "zaq12wsxcde3", "abc123", "abcd1234", "abcdefghij",
            "111111", "iloveyou", "iloveyou123", "admin", "admin12345", "administrator", "welcome", "welcome123",
            "welcome@123", "letmein", "letmein123", "monkey", "dragon", "football", "baseball", "sunshine",
            "princess", "trustno1", "changeme", "changeme123", "secret", "secret1234", "superman", "starwars",
            "whatever", "master", "login", "hello12345", "india@123", "india12345", "fluxpay", "fluxpay123",
            "payflow", "payflow123", "test123456", "testtest", "password!", "password@123");

    public void validate(String password, String email) {
        List<String> problems = new ArrayList<>();
        if (password == null || password.length() < MIN_LENGTH) {
            problems.add("Use at least " + MIN_LENGTH + " characters");
        } else if (password.length() > MAX_LENGTH) {
            problems.add("Use at most " + MAX_LENGTH + " characters");
        } else {
            String lower = password.toLowerCase(Locale.ROOT);
            if (COMMON.contains(lower)) {
                problems.add("This password is too common");
            }
            if (password.chars().distinct().count() < 4) {
                problems.add("Use a less repetitive password");
            }
            if (email != null && !email.isBlank()) {
                String normalized = email.strip().toLowerCase(Locale.ROOT);
                String local = normalized.contains("@") ? normalized.substring(0, normalized.indexOf('@')) : normalized;
                if (lower.equals(normalized) || (local.length() >= 4 && lower.contains(local))) {
                    problems.add("Do not include your email address in the password");
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new PayflowException(ErrorCode.PASSWORD_POLICY, problems.get(0), problems);
        }
    }
}
