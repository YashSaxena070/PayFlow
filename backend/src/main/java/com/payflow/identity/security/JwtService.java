package com.payflow.identity.security;

import com.payflow.common.config.PayflowProperties;
import com.payflow.identity.domain.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Issues and verifies dashboard session tokens (HS256). */
@Component
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    static final String AUDIENCE = "fluxpay-dashboard";
    /** Secrets copied from tutorials and earlier FluxPay defaults; never acceptable. */
    private static final Set<String> KNOWN_PUBLIC_SECRETS = Set.of(
            "404e635266556a586e3272357538782f413f4428472b4b6250645367566b5970",
            "change_me_to_a_long_random_secret_at_least_32_bytes");

    private final SecretKey key;
    private final Duration ttl;
    private final String issuer;
    private final Clock clock;
    private final byte[] derivationSecret;

    public JwtService(PayflowProperties properties, Clock clock) {
        PayflowProperties.Jwt config = properties.getSecurity().getJwt();
        String secret = config.getSecret() == null ? "" : config.getSecret().strip();
        boolean usable = secret.getBytes(StandardCharsets.UTF_8).length >= 32
                && !KNOWN_PUBLIC_SECRETS.contains(secret.toLowerCase(Locale.ROOT));
        byte[] material;
        if (usable) {
            material = secret.getBytes(StandardCharsets.UTF_8);
        } else if (properties.getSecurity().isAllowEphemeralSecrets()) {
            material = new byte[48];
            new SecureRandom().nextBytes(material);
            log.warn(secret.isEmpty()
                    ? "PAYFLOW_JWT_SECRET is not set: using a temporary signing key. Sessions end when the process restarts."
                    : "PAYFLOW_JWT_SECRET is too short or a published example: using a temporary signing key instead.");
        } else {
            throw new IllegalStateException(secret.isEmpty()
                    ? "PAYFLOW_JWT_SECRET is not set. Generate one with `openssl rand -base64 48`."
                    : "PAYFLOW_JWT_SECRET must be at least 32 bytes and must not be a published example value.");
        }
        this.key = Keys.hmacShaKeyFor(material);
        this.derivationSecret = material;
        this.ttl = config.getTtl();
        this.issuer = config.getIssuer();
        this.clock = clock;
    }

    public IssuedToken issue(UUID userId, UUID merchantId, String email, Role role) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(ttl);
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .audience().add(AUDIENCE).and()
                .subject(userId.toString())
                .claim("mid", merchantId.toString())
                .claim("email", email)
                .claim("role", role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    public Optional<TokenClaims> parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .requireAudience(AUDIENCE)
                    .clock(() -> Date.from(clock.instant()))
                    .clockSkewSeconds(30)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return Optional.of(new TokenClaims(UUID.fromString(claims.getSubject()),
                    UUID.fromString(claims.get("mid", String.class)), claims.getIssuedAt().toInstant(), claims.getId()));
        } catch (JwtException | IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }

    /** Secret material for deriving purpose specific keys (for example checkout return tokens). */
    public byte[] deriveKey(String purpose) {
        return com.payflow.common.crypto.Hashing.hmacSha256(derivationSecret, "fluxpay:" + purpose);
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }

    public record TokenClaims(UUID userId, UUID merchantId, Instant issuedAt, String tokenId) {
    }
}
