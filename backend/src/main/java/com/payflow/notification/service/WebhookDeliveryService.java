package com.payflow.notification.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.audit.service.AuditService;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.common.web.Pages;
import com.payflow.notification.domain.DeliveryStatus;
import com.payflow.notification.domain.WebhookDelivery;
import com.payflow.notification.domain.WebhookEndpoint;
import com.payflow.notification.dto.DeliveryResponse;
import com.payflow.notification.repository.WebhookDeliveryRepository;
import com.payflow.notification.repository.WebhookEndpointRepository;
import com.payflow.outbox.domain.EventTypes;
import com.payflow.outbox.service.OutboxService;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Delivery history, manual retries and test events. */
@Service
public class WebhookDeliveryService {

    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final WebhookEndpointService endpointService;
    private final WebhookDispatcher dispatcher;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookDeliveryService(WebhookDeliveryRepository deliveries, WebhookEndpointRepository endpoints,
                                  WebhookEndpointService endpointService, WebhookDispatcher dispatcher,
                                  AuditService audit, PlatformTransactionManager transactionManager, Clock clock) {
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.endpointService = endpointService;
        this.dispatcher = dispatcher;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<DeliveryResponse> list(UUID merchantId, UUID endpointId, DeliveryStatus status, UUID eventId,
                                               Integer page, Integer size) {
        Page<WebhookDelivery> result = deliveries.search(merchantId, endpointId, status, eventId,
                Pages.newestFirst(page, size));
        Map<UUID, String> urls = urls(merchantId);
        return PageResponse.of(result, d -> DeliveryResponse.summary(d, urls.get(d.getEndpointId())));
    }

    @Transactional(readOnly = true)
    public List<DeliveryResponse> forEvent(UUID merchantId, UUID eventId) {
        Map<UUID, String> urls = urls(merchantId);
        return deliveries.findByEventIdAndMerchantIdOrderByCreatedAtAsc(eventId, merchantId).stream()
                .map(d -> DeliveryResponse.summary(d, urls.get(d.getEndpointId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public DeliveryResponse get(UUID merchantId, UUID id) {
        WebhookDelivery delivery = find(merchantId, id);
        return DeliveryResponse.detail(delivery, urls(merchantId).get(delivery.getEndpointId()));
    }

    /** Sends a delivery again right away, including one that already succeeded or gave up. */
    public DeliveryResponse retry(UUID merchantId, UUID id) {
        UUID token = UUID.randomUUID();
        WebhookEndpoint endpoint = tx.execute(status -> {
            WebhookDelivery delivery = find(merchantId, id);
            WebhookEndpoint target = endpoints.findById(delivery.getEndpointId()).orElse(null);
            if (target == null || !target.isEnabled()) {
                throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, HttpStatus.CONFLICT,
                        "Enable the webhook endpoint before retrying its deliveries.");
            }
            Instant now = clock.instant();
            delivery.retryNow(now);
            delivery.claim(token, now.plus(dispatcher.lease()));
            audit.record(merchantId, "webhook_delivery.retried", "webhook_delivery", id,
                    Map.of("eventType", delivery.getEventType(), "endpointId", target.getId().toString()));
            return target;
        });
        dispatcher.deliver(deliveries.findById(id).orElseThrow(), endpoint, token);
        return get(merchantId, id);
    }

    /** Sends a signed {@code webhook.ping} event to the endpoint now and returns the outcome. */
    public DeliveryResponse sendTest(UUID merchantId, UUID endpointId) {
        UUID token = UUID.randomUUID();
        WebhookEndpoint endpoint = endpointService.find(merchantId, endpointId);
        if (!endpoint.isEnabled()) {
            throw new PayflowException(ErrorCode.STATE_TRANSITION_CONFLICT, HttpStatus.CONFLICT,
                    "Enable the webhook endpoint before sending a test event.");
        }
        Instant now = clock.instant();
        UUID eventId = UUID.randomUUID();
        ObjectNode envelope = Json.object();
        envelope.put("id", eventId.toString());
        envelope.put("type", EventTypes.PING);
        envelope.put("apiVersion", OutboxService.API_VERSION);
        envelope.put("createdAt", now.toString());
        envelope.put("merchantId", merchantId.toString());
        ObjectNode object = envelope.putObject("data").putObject("object");
        object.put("endpointId", endpointId.toString());
        object.put("message", "Test event from FluxPay. Respond with any 2xx status to acknowledge it.");
        WebhookDelivery delivery = new WebhookDelivery(endpointId, merchantId, eventId, EventTypes.PING,
                Json.write(envelope), now);
        delivery.claim(token, now.plus(dispatcher.lease()));
        UUID deliveryId = tx.execute(status -> deliveries.save(delivery).getId());
        dispatcher.deliver(deliveries.findById(deliveryId).orElseThrow(), endpoint, token);
        return get(merchantId, deliveryId);
    }

    private WebhookDelivery find(UUID merchantId, UUID id) {
        return deliveries.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Webhook delivery"));
    }

    private Map<UUID, String> urls(UUID merchantId) {
        Map<UUID, String> urls = new HashMap<>();
        endpoints.findByMerchantIdOrderByCreatedAtAsc(merchantId).forEach(e -> urls.put(e.getId(), e.getUrl()));
        return urls;
    }
}
