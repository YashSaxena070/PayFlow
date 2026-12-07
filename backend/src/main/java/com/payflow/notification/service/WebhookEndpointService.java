package com.payflow.notification.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.crypto.SecretCipher;
import com.payflow.common.crypto.Tokens;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.notification.domain.DeliveryStatus;
import com.payflow.notification.domain.WebhookEndpoint;
import com.payflow.notification.dto.CreateWebhookEndpointRequest;
import com.payflow.notification.dto.UpdateWebhookEndpointRequest;
import com.payflow.notification.dto.WebhookEndpointResponse;
import com.payflow.notification.dto.WebhookEndpointResponse.DeliveryStats;
import com.payflow.notification.dto.WebhookSecretResponse;
import com.payflow.notification.repository.WebhookDeliveryRepository;
import com.payflow.notification.repository.WebhookEndpointRepository;
import com.payflow.outbox.domain.EventTypes;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Merchant webhook endpoints: registration, signing secrets and per-endpoint delivery health. */
@Service
public class WebhookEndpointService {

    static final int MAX_ENDPOINTS_PER_MERCHANT = 16;
    static final String SECRET_PREFIX = "whsec_";

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookTargetGuard guard;
    private final SecretCipher cipher;
    private final AuditService audit;
    private final Clock clock;

    public WebhookEndpointService(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                                  WebhookTargetGuard guard, SecretCipher cipher, AuditService audit, Clock clock) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.guard = guard;
        this.cipher = cipher;
        this.audit = audit;
        this.clock = clock;
    }

    static String secretContext(UUID endpointId) {
        return "webhook-endpoint:" + endpointId;
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpointResponse> list(UUID merchantId) {
        Map<UUID, DeliveryStats> stats = stats(merchantId);
        return endpoints.findByMerchantIdOrderByCreatedAtAsc(merchantId).stream()
                .map(e -> WebhookEndpointResponse.from(e, stats.get(e.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public WebhookEndpointResponse get(UUID merchantId, UUID id) {
        WebhookEndpoint endpoint = find(merchantId, id);
        return WebhookEndpointResponse.from(endpoint, stats(merchantId).get(id));
    }

    @Transactional
    public WebhookSecretResponse create(UUID merchantId, CreateWebhookEndpointRequest request) {
        if (endpoints.countByMerchantId(merchantId) >= MAX_ENDPOINTS_PER_MERCHANT) {
            throw new PayflowException(ErrorCode.CONFLICT, HttpStatus.UNPROCESSABLE_ENTITY,
                    "A merchant can have at most " + MAX_ENDPOINTS_PER_MERCHANT + " webhook endpoints");
        }
        String url = guard.validate(request.url());
        List<String> events = normalizeEvents(request.events());
        UUID id = UUID.randomUUID();
        String secret = newSecret();
        WebhookEndpoint endpoint = endpoints.save(new WebhookEndpoint(id, merchantId, url, blankToNull(request.description()),
                events, request.enabled() == null || request.enabled(), cipher.encrypt(secret, secretContext(id)),
                clock.instant()));
        audit.record(merchantId, "webhook_endpoint.created", "webhook_endpoint", id,
                Map.of("url", url, "events", events));
        return new WebhookSecretResponse(WebhookEndpointResponse.from(endpoint, null), secret);
    }

    @Transactional
    public WebhookEndpointResponse update(UUID merchantId, UUID id, UpdateWebhookEndpointRequest request) {
        WebhookEndpoint endpoint = find(merchantId, id);
        String url = request.url() == null ? null : guard.validate(request.url());
        List<String> events = request.events() == null ? null : normalizeEvents(request.events());
        endpoint.update(url, request.description(), events, request.enabled(), clock.instant());
        Map<String, Object> changes = new HashMap<>();
        if (url != null) changes.put("url", url);
        if (events != null) changes.put("events", events);
        if (request.enabled() != null) changes.put("enabled", request.enabled());
        if (request.description() != null) changes.put("description", request.description());
        audit.record(merchantId, "webhook_endpoint.updated", "webhook_endpoint", id, changes);
        return WebhookEndpointResponse.from(endpoint, stats(merchantId).get(id));
    }

    @Transactional
    public void delete(UUID merchantId, UUID id) {
        WebhookEndpoint endpoint = find(merchantId, id);
        endpoints.delete(endpoint);
        audit.record(merchantId, "webhook_endpoint.deleted", "webhook_endpoint", id, Map.of("url", endpoint.getUrl()));
    }

    /** Replaces the signing secret. The old secret stops working immediately. */
    @Transactional
    public WebhookSecretResponse rotateSecret(UUID merchantId, UUID id) {
        WebhookEndpoint endpoint = find(merchantId, id);
        String secret = newSecret();
        endpoint.rotateSecret(cipher.encrypt(secret, secretContext(id)), clock.instant());
        audit.record(merchantId, "webhook_endpoint.secret_rotated", "webhook_endpoint", id, Map.of());
        return new WebhookSecretResponse(WebhookEndpointResponse.from(endpoint, stats(merchantId).get(id)), secret);
    }

    @Transactional
    public WebhookSecretResponse revealSecret(UUID merchantId, UUID id) {
        WebhookEndpoint endpoint = find(merchantId, id);
        String secret = cipher.decrypt(endpoint.getSecretCiphertext(), secretContext(id));
        audit.record(merchantId, "webhook_endpoint.secret_revealed", "webhook_endpoint", id, Map.of());
        return new WebhookSecretResponse(WebhookEndpointResponse.from(endpoint, stats(merchantId).get(id)), secret);
    }

    WebhookEndpoint find(UUID merchantId, UUID id) {
        return endpoints.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Webhook endpoint"));
    }

    private Map<UUID, DeliveryStats> stats(UUID merchantId) {
        Instant since = clock.instant().minus(Duration.ofHours(24));
        Map<UUID, long[]> counts = new HashMap<>();
        Map<UUID, Instant> lastAttempt = new HashMap<>();
        for (Object[] row : deliveries.statsSince(merchantId, since)) {
            UUID endpointId = (UUID) row[0];
            DeliveryStatus status = (DeliveryStatus) row[1];
            long count = ((Number) row[2]).longValue();
            Instant last = (Instant) row[3];
            counts.computeIfAbsent(endpointId, k -> new long[3])[status.ordinal()] += count;
            if (last != null && (lastAttempt.get(endpointId) == null || last.isAfter(lastAttempt.get(endpointId)))) {
                lastAttempt.put(endpointId, last);
            }
        }
        Map<UUID, DeliveryStats> result = new HashMap<>();
        counts.forEach((endpointId, c) -> result.put(endpointId, new DeliveryStats(
                c[DeliveryStatus.SUCCEEDED.ordinal()], c[DeliveryStatus.FAILED.ordinal()],
                c[DeliveryStatus.PENDING.ordinal()], lastAttempt.get(endpointId))));
        return result;
    }

    static List<String> normalizeEvents(List<String> requested) {
        Set<String> events = new LinkedHashSet<>();
        for (String raw : requested) {
            String type = raw == null ? "" : raw.strip();
            if (type.equals(WebhookEndpoint.ALL_EVENTS)) {
                return List.of(WebhookEndpoint.ALL_EVENTS);
            }
            if (!EventTypes.ALL.contains(type)) {
                throw PayflowException.validation("Unknown event type '" + type + "'. Supported: "
                        + String.join(", ", EventTypes.ALL) + ", or * for all");
            }
            events.add(type);
        }
        if (events.isEmpty()) {
            throw PayflowException.validation("events must list at least one event type");
        }
        return List.copyOf(events);
    }

    private static String newSecret() {
        return SECRET_PREFIX + Tokens.base62(40);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
