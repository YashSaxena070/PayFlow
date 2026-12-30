package com.payflow.identity.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.EmailToken;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.EmailTokenRepository;
import com.payflow.identity.repository.UserRepository;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.notification.email.Mailer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Confirms that a user owns their email address. Until they do, they cannot save gateway keys or create API
 * keys, so an account made with someone else's address cannot take payments. Enforced when email can be sent.
 */
@Service
public class EmailVerificationService {

    private static final Duration TOKEN_TTL = Duration.ofHours(24);
    private static final int MAX_SENDS_PER_HOUR = 5;

    private final EmailTokenRepository tokens;
    private final UserRepository users;
    private final Mailer mailer;
    private final PayflowProperties properties;
    private final boolean required;
    private final Clock clock;

    public EmailVerificationService(EmailTokenRepository tokens, UserRepository users, Mailer mailer,
                                    PayflowProperties properties,
                                    @Value("${payflow.email.verification-required:true}") boolean required, Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.mailer = mailer;
        this.properties = properties;
        this.required = required;
        this.clock = clock;
    }

    /** Verification is enforced only when it is required and emails can actually be delivered. */
    public boolean enforced() {
        return required && mailer.configured();
    }

    @Transactional
    public void send(User user) {
        Instant now = clock.instant();
        tokens.invalidateAll(user.getId(), EmailToken.VERIFY_EMAIL, now);
        String raw = Tokens.urlSafe(32);
        tokens.save(new EmailToken(user.getId(), EmailToken.VERIFY_EMAIL, Hashing.sha256Hex(raw), now.plus(TOKEN_TTL), now));
        mailer.send(user.getEmail(), "Confirm your email for FluxPay",
                "Confirm that this is your email address to finish setting up FluxPay:\n\n"
                        + properties.getCheckoutUrl() + "/verify-email?token=" + raw + "\n\n"
                        + "The link works once and expires in 24 hours. If you didn't sign up for FluxPay, ignore this email.");
    }

    @Transactional
    public void resend(AuthPrincipal principal) {
        User user = users.findById(principal.userId()).orElseThrow(() -> new PayflowException(ErrorCode.UNAUTHORIZED));
        if (user.isEmailVerified()) {
            return;
        }
        Instant hourAgo = clock.instant().minus(Duration.ofHours(1));
        if (tokens.countByUserIdAndPurposeAndCreatedAtAfter(user.getId(), EmailToken.VERIFY_EMAIL, hourAgo) >= MAX_SENDS_PER_HOUR) {
            throw new PayflowException(ErrorCode.RATE_LIMIT_EXCEEDED, "Too many emails sent. Try again in an hour.");
        }
        send(user);
    }

    @Transactional
    public void verify(String rawToken) {
        if (rawToken == null || rawToken.length() < 20 || rawToken.length() > 100) {
            throw new PayflowException(ErrorCode.EMAIL_TOKEN_INVALID);
        }
        Instant now = clock.instant();
        EmailToken token = tokens.findByTokenHashAndPurpose(Hashing.sha256Hex(rawToken), EmailToken.VERIFY_EMAIL)
                .filter(t -> t.usableAt(now))
                .orElseThrow(() -> new PayflowException(ErrorCode.EMAIL_TOKEN_INVALID));
        token.use(now);
        User user = users.findById(token.getUserId()).orElseThrow(() -> new PayflowException(ErrorCode.EMAIL_TOKEN_INVALID));
        user.markEmailVerified(now);
        tokens.invalidateAll(user.getId(), EmailToken.VERIFY_EMAIL, now);
    }

    /** Refuses the action for a user whose email is not confirmed yet (when enforced). */
    @Transactional(readOnly = true)
    public void requireVerified(UUID userId) {
        if (!enforced()) {
            return;
        }
        boolean verified = users.findById(userId).map(User::isEmailVerified).orElse(false);
        if (!verified) {
            throw new PayflowException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
    }
}
