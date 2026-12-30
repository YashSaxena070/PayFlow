package com.payflow.identity.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.UserRepository;
import com.payflow.identity.security.AuthPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Asks a signed-in user for their password again before a sensitive change, such as replacing gateway keys. A
 * stolen dashboard session alone then cannot redirect a merchant's payments to someone else's gateway account.
 * With two-factor authentication on, a current code is needed as well. Wrong passwords and codes count towards
 * the same lockout as sign-in, so this cannot be used to guess either.
 */
@Service
public class StepUpAuth {

    private final UserRepository users;
    private final MfaVerifier mfa;
    private final PasswordEncoder passwordEncoder;
    private final PayflowProperties properties;
    private final Clock clock;

    public StepUpAuth(UserRepository users, MfaVerifier mfa, PasswordEncoder passwordEncoder,
                      PayflowProperties properties, Clock clock) {
        this.users = users;
        this.mfa = mfa;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    /** Commits its own transaction so a failed attempt is recorded even though the caller's request fails. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = PayflowException.class)
    public void confirmPassword(AuthPrincipal principal, String password, String mfaCode) {
        if (principal == null || !principal.isUser()) {
            // API keys can never manage credentials (see Permissions.API_KEY_SCOPES); refuse anything else too.
            throw new PayflowException(ErrorCode.FORBIDDEN);
        }
        if (password == null || password.isEmpty()) {
            throw new PayflowException(ErrorCode.PASSWORD_CONFIRMATION_REQUIRED);
        }
        Instant now = clock.instant();
        User user = users.findById(principal.userId()).orElseThrow(() -> new PayflowException(ErrorCode.FORBIDDEN));
        if (user.isLocked(now)) {
            throw new PayflowException(ErrorCode.ACCOUNT_LOCKED);
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            PayflowProperties.Login policy = properties.getSecurity().getLogin();
            user.recordFailedLogin(policy.getMaxFailures(), policy.getLockout(), now);
            users.save(user);
            throw new PayflowException(ErrorCode.PASSWORD_CONFIRMATION_FAILED);
        }
        // With two-factor authentication on, a password alone is not enough either.
        if (user.isMfaEnabled()) {
            if (mfaCode == null || mfaCode.isBlank()) {
                throw new PayflowException(ErrorCode.MFA_CODE_REQUIRED);
            }
            if (!mfa.verifyAndConsume(user, mfaCode)) {
                PayflowProperties.Login policy = properties.getSecurity().getLogin();
                user.recordFailedLogin(policy.getMaxFailures(), policy.getLockout(), now);
                users.save(user);
                throw new PayflowException(ErrorCode.MFA_CODE_INVALID);
            }
            users.save(user);
        }
    }
}
