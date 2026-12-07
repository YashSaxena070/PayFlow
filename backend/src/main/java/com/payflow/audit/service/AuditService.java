package com.payflow.audit.service;

import com.payflow.audit.domain.AuditLog;
import com.payflow.audit.dto.AuditLogResponse;
import com.payflow.audit.repository.AuditLogRepository;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.json.Json;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.common.web.Pages;
import com.payflow.common.web.RequestContext;
import com.payflow.identity.security.AuthPrincipal;
import com.payflow.identity.security.CurrentPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Append-only record of security relevant and money moving actions, scoped per merchant. */
@Service
public class AuditService {

    public static final UUID SYSTEM_ACTOR = new UUID(0L, 0L);
    private static final Set<String> SENSITIVE_KEYS = Set.of("password", "secret", "secretkey", "keysecret",
            "apikey", "salt", "hmackey", "webhooksecret", "token", "authorization", "credentials");

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Records an action by the authenticated caller, or by the system when there is none. */
    @Transactional
    public void record(UUID merchantId, String action, String resourceType, Object resourceId, Map<String, ?> metadata) {
        AuthPrincipal principal = CurrentPrincipal.find().orElse(null);
        if (principal != null) {
            recordAs(merchantId, principal.actorId(), principal.type().name(), principal.actorLabel(), action,
                    resourceType, resourceId, metadata);
        } else {
            recordAs(merchantId, SYSTEM_ACTOR, "SYSTEM", "FluxPay", action, resourceType, resourceId, metadata);
        }
    }

    @Transactional
    public void recordAs(UUID merchantId, UUID actorId, String actorType, String actorLabel, String action,
                         String resourceType, Object resourceId, Map<String, ?> metadata) {
        String metadataJson = metadata == null || metadata.isEmpty() ? null : Json.write(redact(metadata));
        repository.save(new AuditLog(merchantId, actorId, actorType, actorLabel, action, resourceType,
                String.valueOf(resourceId), metadataJson, CorrelationIdContext.get(), RequestContext.clientIp(),
                clock.instant()));
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> list(UUID merchantId, String action, String resourceType, String resourceId,
                                               Integer page, Integer size) {
        return PageResponse.of(repository.search(merchantId, blankToNull(action), blankToNull(resourceType),
                blankToNull(resourceId), Pages.newestFirst(page, size)), AuditLogResponse::from);
    }

    private static Map<String, Object> redact(Map<String, ?> metadata) {
        Map<String, Object> copy = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            String normalized = key.replace("_", "").replace("-", "").toLowerCase();
            copy.put(key, SENSITIVE_KEYS.contains(normalized) ? "[redacted]" : value);
        });
        return copy;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
