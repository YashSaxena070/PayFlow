package com.payflow.notification.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.SecretCipher;
import com.payflow.notification.domain.WebhookDelivery;
import com.payflow.notification.domain.WebhookEndpoint;
import com.payflow.notification.repository.WebhookDeliveryRepository;
import com.payflow.notification.repository.WebhookEndpointRepository;
import com.payflow.outbox.domain.EventTypes;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Sends due webhook deliveries. Deliveries are claimed with a lease (an UPDATE that only succeeds for unclaimed
 * rows), so any number of FluxPay instances can dispatch at once without sending a delivery twice. Failed attempts
 * are retried with exponential backoff: 1m, 5m, 30m, 2h, 6h, 12h, then daily, up to
 * {@code payflow.webhooks.max-attempts}.
 */
@Service
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(6), Duration.ofHours(12), Duration.ofHours(24));
    private static final int CONCURRENCY = 8;
    private static final Duration DRAIN_BUDGET = Duration.ofSeconds(10);

    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final WebhookSender sender;
    private final SecretCipher cipher;
    private final PayflowProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ExecutorService pool;

    public WebhookDispatcher(WebhookDeliveryRepository deliveries, WebhookEndpointRepository endpoints,
                             WebhookSender sender, SecretCipher cipher, PayflowProperties properties,
                             PlatformTransactionManager transactionManager, Clock clock) {
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.sender = sender;
        this.cipher = cipher;
        this.properties = properties;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
        AtomicInteger counter = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(CONCURRENCY, runnable -> {
            Thread thread = new Thread(runnable, "fluxpay-webhook-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PreDestroy
    void shutdown() {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(properties.getWebhooks().getTimeout().toSeconds() + 5, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /** Scheduled entry point: sends due deliveries until none are left or the time budget is used. */
    public void dispatchDue() {
        long deadline = System.nanoTime() + DRAIN_BUDGET.toNanos();
        int batchSize = Math.max(1, properties.getWebhooks().getBatchSize());
        try {
            int sent;
            do {
                sent = dispatchBatch(batchSize);
            } while (sent == batchSize && System.nanoTime() < deadline);
        } catch (RuntimeException e) {
            log.error("Webhook dispatch failed", e);
        }
    }

    int dispatchBatch(int batchSize) {
        Instant now = clock.instant();
        List<UUID> due = deliveries.findDue(now, PageRequest.of(0, batchSize));
        if (due.isEmpty()) {
            return 0;
        }
        UUID token = UUID.randomUUID();
        Integer claimed = tx.execute(status -> deliveries.claim(due, token, now.plus(lease()), now));
        if (claimed == null || claimed == 0) {
            return 0;
        }
        List<WebhookDelivery> batch = deliveries.findByClaimToken(token);
        Set<UUID> endpointIds = batch.stream().map(WebhookDelivery::getEndpointId).collect(Collectors.toSet());
        Map<UUID, WebhookEndpoint> byId = new LinkedHashMap<>();
        endpoints.findAllById(endpointIds).forEach(e -> byId.put(e.getId(), e));

        List<Future<?>> futures = new ArrayList<>();
        for (WebhookDelivery delivery : batch) {
            futures.add(pool.submit(() -> deliver(delivery, byId.get(delivery.getEndpointId()), token)));
        }
        for (Future<?> future : futures) {
            try {
                future.get(lease().toMillis(), TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                log.warn("Webhook delivery task did not finish cleanly: {}", e.toString());
            }
        }
        return batch.size();
    }

    /** Sends one delivery that the caller has already claimed with {@code token}, and records the outcome. */
    void deliver(WebhookDelivery delivery, WebhookEndpoint endpoint, UUID token) {
        if (endpoint == null || !endpoint.isEnabled()) {
            record(delivery.getId(), token, d -> d.abandoned(endpoint == null
                    ? "The endpoint was deleted." : "The endpoint is disabled."));
            return;
        }
        String secret;
        try {
            secret = cipher.decrypt(endpoint.getSecretCiphertext(), WebhookEndpointService.secretContext(endpoint.getId()));
        } catch (RuntimeException e) {
            log.error("Cannot decrypt the signing secret of webhook endpoint {}", endpoint.getId());
            record(delivery.getId(), token, d -> d.failed(null, null,
                    "The signing secret could not be decrypted; rotate the secret.", 0, retryAt(d), clock.instant()));
            return;
        }
        int attempt = delivery.getAttemptCount() + 1;
        WebhookSender.Outcome outcome = sender.send(endpoint.getUrl(), secret, delivery.getPayload(), Map.of(
                "FluxPay-Event-Id", delivery.getEventId().toString(),
                "FluxPay-Event-Type", delivery.getEventType(),
                "FluxPay-Delivery-Id", delivery.getId().toString(),
                "FluxPay-Delivery-Attempt", Integer.toString(attempt)));
        record(delivery.getId(), token, d -> {
            Instant now = clock.instant();
            if (outcome.success()) {
                d.succeeded(outcome.status(), outcome.body(), outcome.durationMs(), now);
            } else {
                d.failed(outcome.status(), outcome.body(), outcome.error(), outcome.durationMs(), retryAt(d), now);
            }
        });
        if (!outcome.success()) {
            log.info("Webhook delivery {} of {} to {} failed (attempt {}): {}", delivery.getId(),
                    delivery.getEventType(), endpoint.getUrl(), attempt, outcome.error());
        }
    }

    private void record(UUID deliveryId, UUID token, java.util.function.Consumer<WebhookDelivery> change) {
        tx.executeWithoutResult(status -> deliveries.findById(deliveryId).ifPresent(d -> {
            if (d.isClaimedBy(token)) {
                change.accept(d);
            }
        }));
    }

    /** When the next automatic attempt happens after the one being recorded, or null to give up. */
    private Instant retryAt(WebhookDelivery delivery) {
        int attemptsAfterThis = delivery.getAttemptCount() + 1;
        if (EventTypes.PING.equals(delivery.getEventType())
                || attemptsAfterThis >= properties.getWebhooks().getMaxAttempts()) {
            return null;
        }
        Duration wait = BACKOFF.get(Math.min(attemptsAfterThis - 1, BACKOFF.size() - 1));
        return clock.instant().plus(wait);
    }

    Duration lease() {
        return properties.getWebhooks().getTimeout().multipliedBy(2).plusSeconds(30);
    }
}
