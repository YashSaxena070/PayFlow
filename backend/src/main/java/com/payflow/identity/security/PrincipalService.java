package com.payflow.identity.security;

import com.payflow.common.crypto.Hashing;
import com.payflow.identity.domain.ApiCredential;
import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.User;
import com.payflow.identity.repository.ApiCredentialRepository;
import com.payflow.identity.repository.MerchantUserRepository;
import com.payflow.merchant.domain.Merchant;
import com.payflow.merchant.repository.MerchantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Resolves credentials presented on a request into a principal. Roles are read from the database on every
 * request, so role changes, removals and password changes take effect immediately.
 */
@Service
public class PrincipalService {

    private static final Duration LAST_USED_THROTTLE = Duration.ofMinutes(5);

    private final MerchantUserRepository memberships;
    private final ApiCredentialRepository apiCredentials;
    private final MerchantRepository merchants;
    private final Clock clock;

    public PrincipalService(MerchantUserRepository memberships, ApiCredentialRepository apiCredentials,
                            MerchantRepository merchants, Clock clock) {
        this.memberships = memberships;
        this.apiCredentials = apiCredentials;
        this.merchants = merchants;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<AuthPrincipal> fromToken(JwtService.TokenClaims claims) {
        Optional<MerchantUser> membership = memberships.findMembership(claims.merchantId(), claims.userId());
        if (membership.isEmpty()) {
            return Optional.empty();
        }
        MerchantUser mu = membership.get();
        User user = mu.getUser();
        if (user.getStatus() != User.Status.ACTIVE || !mu.getMerchant().isActive()) {
            return Optional.empty();
        }
        // Tokens issued before the last password change are no longer valid.
        Instant changed = user.getPasswordChangedAt();
        if (changed != null && claims.issuedAt().isBefore(changed.truncatedTo(ChronoUnit.SECONDS))) {
            return Optional.empty();
        }
        return Optional.of(AuthPrincipal.user(mu.getMerchant().getId(), user.getId(), user.getEmail(), mu.getRole()));
    }

    @Transactional
    public Optional<AuthPrincipal> fromApiKey(String rawKey) {
        if (rawKey == null || rawKey.length() < 20 || rawKey.length() > 200) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<ApiCredential> found = apiCredentials.findBySecretHash(Hashing.sha256Hex(rawKey));
        if (found.isEmpty() || !found.get().isActive(now)) {
            return Optional.empty();
        }
        ApiCredential credential = found.get();
        boolean merchantActive = merchants.findById(credential.getMerchantId()).map(Merchant::isActive).orElse(false);
        if (!merchantActive) {
            return Optional.empty();
        }
        apiCredentials.touch(credential.getId(), now, now.minus(LAST_USED_THROTTLE));
        return Optional.of(AuthPrincipal.apiKey(credential.getMerchantId(), credential.getId(),
                credential.getKeyPrefix(), credential.scopeSet()));
    }
}
