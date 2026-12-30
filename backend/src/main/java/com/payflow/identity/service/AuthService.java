package com.payflow.identity.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.Role;
import com.payflow.identity.domain.User;
import com.payflow.identity.dto.AuthResponse;
import com.payflow.identity.dto.ChangePasswordRequest;
import com.payflow.identity.dto.LoginRequest;
import com.payflow.identity.dto.RegisterRequest;
import com.payflow.identity.dto.SessionResponse;
import com.payflow.identity.repository.MerchantUserRepository;
import com.payflow.identity.repository.UserRepository;
import com.payflow.notification.email.AccountAlerts;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.identity.security.JwtService;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.service.MerchantService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository users;
    private final MerchantUserRepository memberships;
    private final MerchantService merchantService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final JwtService jwtService;
    private final AuditService audit;
    private final PayflowProperties properties;
    private final MfaVerifier mfa;
    private final EmailVerificationService emailVerification;
    private final AccountAlerts alerts;
    private final Clock clock;
    /** Compared against when the email is unknown, so response time does not reveal which emails exist. */
    private final String dummyHash;

    public AuthService(UserRepository users, MerchantUserRepository memberships, MerchantService merchantService,
                       PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy, JwtService jwtService,
                       AuditService audit, PayflowProperties properties, MfaVerifier mfa,
                       EmailVerificationService emailVerification, AccountAlerts alerts, Clock clock) {
        this.mfa = mfa;
        this.emailVerification = emailVerification;
        this.alerts = alerts;
        this.users = users;
        this.memberships = memberships;
        this.merchantService = merchantService;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.jwtService = jwtService;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(Tokens.base62(24));
    }

    @Transactional(noRollbackFor = PayflowException.class)
    public AuthResponse login(LoginRequest request) {
        Instant now = clock.instant();
        User user = users.findByEmail(User.normalizeEmail(request.email())).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw new PayflowException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (user.isLocked(now)) {
            long minutes = Math.max(1, Duration.between(now, user.getLockedUntil()).toMinutes() + 1);
            throw new PayflowException(ErrorCode.ACCOUNT_LOCKED,
                    "Too many failed sign-in attempts. Try again in " + minutes + " minute" + (minutes == 1 ? "" : "s") + ".");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            PayflowProperties.Login policy = properties.getSecurity().getLogin();
            user.recordFailedLogin(policy.getMaxFailures(), policy.getLockout(), now);
            throw new PayflowException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (user.isMfaEnabled()) {
            if (request.otp() == null || request.otp().isBlank()) {
                // The password was right; ask for the second factor. Not counted as a failure.
                throw new PayflowException(ErrorCode.MFA_REQUIRED);
            }
            if (!mfa.verifyAndConsume(user, request.otp())) {
                PayflowProperties.Login policy = properties.getSecurity().getLogin();
                user.recordFailedLogin(policy.getMaxFailures(), policy.getLockout(), now);
                throw new PayflowException(ErrorCode.MFA_INVALID);
            }
        }
        if (user.getStatus() != User.Status.ACTIVE) {
            throw new PayflowException(ErrorCode.ACCOUNT_DISABLED);
        }
        List<MerchantUser> userMemberships = activeMemberships(user.getId());
        if (userMemberships.isEmpty()) {
            throw new PayflowException(ErrorCode.ACCOUNT_DISABLED, "This account is not a member of any active merchant");
        }
        MerchantUser selected = userMemberships.get(0);
        if (request.merchantId() != null) {
            selected = userMemberships.stream().filter(m -> m.getMerchant().getId().equals(request.merchantId()))
                    .findFirst().orElse(selected);
        }
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(request.password()));
        }
        user.recordSuccessfulLogin(now);
        audit.recordAs(selected.getMerchant().getId(), user.getId(), "USER", user.getEmail(), "auth.login", "user",
                user.getId(), null);
        return issue(user, selected, userMemberships);
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (!properties.getSecurity().isSignupEnabled()) {
            throw new PayflowException(ErrorCode.SIGNUP_DISABLED);
        }
        String email = User.normalizeEmail(request.email());
        passwordPolicy.validate(request.password(), email);
        if (users.existsByEmail(email)) {
            throw new PayflowException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        Instant now = clock.instant();
        Merchant merchant = merchantService.create(request.businessName(), email, request.countryCode());
        User user = users.save(new User(email, passwordEncoder.encode(request.password()), request.fullName().strip(), now));
        MerchantUser membership = memberships.save(new MerchantUser(merchant, user, Role.ADMIN, now));
        user.recordSuccessfulLogin(now);
        audit.recordAs(merchant.getId(), user.getId(), "USER", email, "merchant.created", "merchant", merchant.getId(),
                Map.of("name", merchant.getName()));
        emailVerification.send(user);
        return issue(user, membership, List.of(membership));
    }

    @Transactional(readOnly = true)
    public SessionResponse session(AuthPrincipal principal) {
        MerchantUser membership = memberships.findMembership(principal.merchantId(), principal.userId())
                .orElseThrow(() -> new PayflowException(ErrorCode.UNAUTHORIZED));
        return toSession(membership.getUser(), membership, activeMemberships(principal.userId()));
    }

    @Transactional(readOnly = true)
    public AuthResponse switchMerchant(AuthPrincipal principal, UUID merchantId) {
        MerchantUser membership = memberships.findMembership(merchantId, principal.userId())
                .filter(m -> m.getMerchant().isActive())
                .orElseThrow(() -> new PayflowException(ErrorCode.FORBIDDEN, "You are not a member of that merchant"));
        return issue(membership.getUser(), membership, activeMemberships(principal.userId()));
    }

    @Transactional
    public AuthResponse changePassword(AuthPrincipal principal, ChangePasswordRequest request) {
        MerchantUser membership = memberships.findMembership(principal.merchantId(), principal.userId())
                .orElseThrow(() -> new PayflowException(ErrorCode.UNAUTHORIZED));
        User user = membership.getUser();
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new PayflowException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }
        passwordPolicy.validate(request.newPassword(), user.getEmail());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new PayflowException(ErrorCode.PASSWORD_POLICY, "Choose a password you have not used here before");
        }
        user.changePassword(passwordEncoder.encode(request.newPassword()), clock.instant());
        audit.record(principal.merchantId(), "auth.password_changed", "user", user.getId(), null);
        alerts.passwordChanged(user);
        // Earlier tokens are now invalid; return a fresh one for this session.
        return issue(user, membership, activeMemberships(user.getId()));
    }

    private List<MerchantUser> activeMemberships(UUID userId) {
        return memberships.findByUserId(userId).stream().filter(m -> m.getMerchant().isActive()).toList();
    }

    private AuthResponse issue(User user, MerchantUser membership, List<MerchantUser> all) {
        JwtService.IssuedToken token = jwtService.issue(user.getId(), membership.getMerchant().getId(), user.getEmail(),
                membership.getRole());
        return new AuthResponse(token.token(), token.expiresAt(), toSession(user, membership, all));
    }

    private SessionResponse toSession(User user, MerchantUser membership, List<MerchantUser> all) {
        Merchant merchant = membership.getMerchant();
        return new SessionResponse(
                new SessionResponse.UserView(user.getId(), user.getEmail(), user.getFullName(), user.getLastLoginAt(),
                        user.isEmailVerified(), emailVerification.enforced(), user.isMfaEnabled()),
                new SessionResponse.MerchantView(merchant.getId(), merchant.getName(), merchant.getBrandColor()),
                membership.getRole().name(),
                membership.getRole().permissions().stream().sorted().toList(),
                all.stream().map(m -> new SessionResponse.MembershipView(m.getMerchant().getId(), m.getMerchant().getName(),
                        m.getRole().name())).toList(),
                properties.getEnvironment());
    }
}
