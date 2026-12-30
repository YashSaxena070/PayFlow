package com.payflow.identity.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.crypto.SecretCipher;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.UserRepository;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.notification.email.AccountAlerts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/** Turns TOTP two-factor authentication on and off for the signed-in user. */
@Service
public class MfaService {

    private static final int RECOVERY_CODES = 10;

    private final UserRepository users;
    private final SecretCipher cipher;
    private final StepUpAuth stepUp;
    private final AccountAlerts alerts;
    private final AuditService audit;
    private final Clock clock;

    public MfaService(UserRepository users, SecretCipher cipher, StepUpAuth stepUp, AccountAlerts alerts,
                      AuditService audit, Clock clock) {
        this.users = users;
        this.cipher = cipher;
        this.stepUp = stepUp;
        this.alerts = alerts;
        this.audit = audit;
        this.clock = clock;
    }

    public record Setup(String secret, String otpauthUri) {
    }

    /** Step 1: after the password, a new secret for the authenticator app. Not active until confirmed. */
    @Transactional
    public Setup setup(AuthPrincipal principal, String password) {
        stepUp.confirmPassword(principal, password, null);
        User user = user(principal);
        if (user.isMfaEnabled()) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, "Two-factor authentication is already on.");
        }
        String secret = Totp.newSecret();
        user.startMfaSetup(cipher.encrypt(secret, MfaVerifier.cipherContext(user)));
        return new Setup(secret, Totp.otpauthUri("FluxPay", user.getEmail(), secret));
    }

    /** Step 2: a code from the app proves it was set up; returns the recovery codes, shown once. */
    @Transactional
    public List<String> enable(AuthPrincipal principal, String code) {
        User user = user(principal);
        if (user.isMfaEnabled()) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, "Two-factor authentication is already on.");
        }
        if (user.getTotpSecretCiphertext() == null) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, "Start the setup again.");
        }
        String secret = cipher.decrypt(user.getTotpSecretCiphertext(), MfaVerifier.cipherContext(user));
        OptionalLong step = Totp.verify(secret, code, clock.instant().getEpochSecond(), null);
        if (step.isEmpty()) {
            throw new PayflowException(ErrorCode.MFA_CODE_INVALID);
        }
        List<String> codes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            String raw = Tokens.base62(10).toLowerCase(Locale.ROOT);
            codes.add(raw.substring(0, 5) + "-" + raw.substring(5));
            hashes.add(Hashing.sha256Hex(raw));
        }
        user.enableMfa(Json.write(hashes), step.getAsLong(), clock.instant());
        audit.record(principal.merchantId(), "auth.mfa_enabled", "user", user.getId(), null);
        alerts.mfaChanged(user, true);
        return codes;
    }

    /** Needs the password and a current code (or a recovery code). */
    @Transactional
    public void disable(AuthPrincipal principal, String password, String code) {
        stepUp.confirmPassword(principal, password, code);
        User user = user(principal);
        user.disableMfa();
        audit.record(principal.merchantId(), "auth.mfa_disabled", "user", user.getId(), null);
        alerts.mfaChanged(user, false);
    }

    private User user(AuthPrincipal principal) {
        if (principal == null || !principal.isUser()) {
            throw new PayflowException(ErrorCode.FORBIDDEN);
        }
        return users.findById(principal.userId()).orElseThrow(() -> new PayflowException(ErrorCode.UNAUTHORIZED));
    }
}
