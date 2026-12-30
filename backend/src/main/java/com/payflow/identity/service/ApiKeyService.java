package com.payflow.identity.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.PayflowException;
import com.payflow.identity.domain.ApiCredential;
import com.payflow.identity.domain.Permissions;
import com.payflow.identity.dto.ApiKeyResponse;
import com.payflow.identity.dto.CreateApiKeyRequest;
import com.payflow.identity.dto.CreatedApiKeyResponse;
import com.payflow.identity.repository.ApiCredentialRepository;
import com.payflow.identity.security.AuthPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ApiKeyService {

    private static final int PREFIX_LENGTH = 16;
    private static final int MAX_ACTIVE_KEYS = 50;

    private final ApiCredentialRepository repository;
    private final AuditService audit;
    private final PayflowProperties properties;
    private final Clock clock;

    private final EmailVerificationService emailVerification;

    public ApiKeyService(ApiCredentialRepository repository, AuditService audit, PayflowProperties properties,
                         EmailVerificationService emailVerification, Clock clock) {
        this.emailVerification = emailVerification;
        this.repository = repository;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public CreatedApiKeyResponse create(AuthPrincipal principal, CreateApiKeyRequest request) {
        if (principal.isUser()) {
            emailVerification.requireVerified(principal.userId());
        }
        Set<String> scopes = resolveScopes(request.scopes());
        Instant now = clock.instant();
        long active = repository.findByMerchantIdOrderByCreatedAtDesc(principal.merchantId()).stream()
                .filter(k -> k.isActive(now)).count();
        if (active >= MAX_ACTIVE_KEYS) {
            throw PayflowException.validation("A merchant can have at most " + MAX_ACTIVE_KEYS + " active API keys");
        }
        String secret = "pf_" + (properties.isProduction() ? "live" : "test") + "_" + Tokens.base62(40);
        Instant expiresAt = request.expiresInDays() == null ? null : now.plus(Duration.ofDays(request.expiresInDays()));
        ApiCredential key = repository.save(new ApiCredential(principal.merchantId(), request.name().strip(),
                secret.substring(0, PREFIX_LENGTH), Hashing.sha256Hex(secret), scopes, expiresAt, principal.actorId(), now));
        audit.record(principal.merchantId(), "api_key.created", "api_key", key.getId(),
                Map.of("name", key.getName(), "scopes", List.copyOf(scopes)));
        return new CreatedApiKeyResponse(ApiKeyResponse.from(key, now), secret);
    }

    @Transactional(readOnly = true)
    public List<ApiKeyResponse> list(UUID merchantId) {
        Instant now = clock.instant();
        return repository.findByMerchantIdOrderByCreatedAtDesc(merchantId).stream()
                .map(k -> ApiKeyResponse.from(k, now)).toList();
    }

    @Transactional
    public ApiKeyResponse revoke(UUID merchantId, UUID keyId) {
        ApiCredential key = repository.findByIdAndMerchantId(keyId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("API key"));
        Instant now = clock.instant();
        if (key.getRevokedAt() == null) {
            key.setRevokedAt(now);
            audit.record(merchantId, "api_key.revoked", "api_key", key.getId(), Map.of("name", key.getName()));
        }
        return ApiKeyResponse.from(key, now);
    }

    static Set<String> resolveScopes(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return new LinkedHashSet<>(Permissions.DEFAULT_API_KEY_SCOPES);
        }
        Set<String> scopes = new LinkedHashSet<>();
        for (String scope : requested) {
            String s = scope == null ? "" : scope.strip();
            if (!Permissions.API_KEY_SCOPES.contains(s)) {
                throw PayflowException.validation("Unsupported API key scope: " + s
                        + ". Allowed: " + String.join(", ", Permissions.API_KEY_SCOPES.stream().sorted().toList()));
            }
            scopes.add(s);
        }
        return scopes;
    }
}
