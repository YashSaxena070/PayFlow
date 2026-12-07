package com.payflow.notification.service;

import com.payflow.notification.domain.WebhookDelivery;
import com.payflow.notification.domain.WebhookEndpoint;
import com.payflow.notification.repository.WebhookDeliveryRepository;
import com.payflow.notification.repository.WebhookEndpointRepository;
import com.payflow.outbox.domain.OutboxEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Turns an event into one pending delivery per subscribed, enabled endpoint of its merchant. */
@Service
public class WebhookFanout {

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final Clock clock;

    public WebhookFanout(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries, Clock clock) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    /**
     * Idempotent: an endpoint that already has a delivery for the event is skipped, so a relay retry never sends an
     * event twice. Endpoints created after the event happened do not receive it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int fanOut(OutboxEvent event) {
        if (event.getMerchantId() == null) {
            return 0;
        }
        int created = 0;
        for (WebhookEndpoint endpoint : endpoints.findByMerchantIdAndEnabledTrue(event.getMerchantId())) {
            if (!endpoint.subscribesTo(event.getEventType())
                    || endpoint.getCreatedAt().isAfter(event.getOccurredAt())
                    || deliveries.existsByEndpointIdAndEventId(endpoint.getId(), event.getId())) {
                continue;
            }
            deliveries.save(new WebhookDelivery(endpoint.getId(), event.getMerchantId(), event.getId(),
                    event.getEventType(), event.getPayload(), clock.instant()));
            created++;
        }
        return created;
    }
}
