package com.payflow.outbox.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.notification.service.WebhookFanout;
import com.payflow.outbox.domain.OutboxEvent;
import com.payflow.outbox.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Moves committed events out of the outbox: creates the merchant's webhook deliveries and, when Kafka is enabled,
 * publishes the event to {@code payflow.kafka.topic} (key: the payment or refund id, so one object's events stay
 * in order). Events are claimed with a lease, so several instances can relay at once. Delivery is at least once:
 * consumers should de-duplicate on the event id.
 */
@Service
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Duration DRAIN_BUDGET = Duration.ofSeconds(5);
    private static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(5), Duration.ofSeconds(30),
            Duration.ofMinutes(2), Duration.ofMinutes(10));

    private final OutboxEventRepository repository;
    private final WebhookFanout fanout;
    private final ObjectProvider<KafkaTemplate<String, String>> kafka;
    private final PayflowProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OutboxRelay(OutboxEventRepository repository, WebhookFanout fanout,
                       ObjectProvider<KafkaTemplate<String, String>> kafka, PayflowProperties properties,
                       PlatformTransactionManager transactionManager, Clock clock) {
        this.repository = repository;
        this.fanout = fanout;
        this.kafka = kafka;
        this.properties = properties;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Scheduled entry point: relays due events until none are left or the time budget is used. */
    public void relayDue() {
        long deadline = System.nanoTime() + DRAIN_BUDGET.toNanos();
        int batchSize = Math.max(1, properties.getOutbox().getBatchSize());
        try {
            int relayed;
            do {
                relayed = relayBatch(batchSize);
            } while (relayed == batchSize && System.nanoTime() < deadline);
        } catch (RuntimeException e) {
            log.error("Outbox relay failed", e);
        }
    }

    int relayBatch(int batchSize) {
        Instant now = clock.instant();
        List<UUID> due = repository.findDue(now, PageRequest.of(0, batchSize));
        if (due.isEmpty()) {
            return 0;
        }
        UUID token = UUID.randomUUID();
        Integer claimed = tx.execute(status -> repository.claim(due, token, now.plus(LEASE), now));
        if (claimed == null || claimed == 0) {
            return 0;
        }
        List<OutboxEvent> events = repository.findByClaimTokenOrderByOccurredAtAsc(token);
        for (OutboxEvent event : events) {
            relay(event);
        }
        return events.size();
    }

    private void relay(OutboxEvent event) {
        try {
            tx.executeWithoutResult(status -> repository.findById(event.getId()).ifPresent(fanout::fanOut));
            if (properties.getKafka().isEnabled()) {
                publish(event);
            }
            tx.executeWithoutResult(status -> repository.findById(event.getId())
                    .ifPresent(e -> e.markPublished(clock.instant())));
        } catch (RuntimeException | ExecutionException | TimeoutException e) {
            String message = e instanceof ExecutionException && e.getCause() != null
                    ? e.getCause().toString() : e.toString();
            log.warn("Could not relay event {} ({}): {}", event.getId(), event.getEventType(), message);
            tx.executeWithoutResult(status -> repository.findById(event.getId()).ifPresent(e2 -> {
                Duration wait = BACKOFF.get(Math.min(e2.getPublishAttempts(), BACKOFF.size() - 1));
                e2.markFailed(message, clock.instant().plus(wait));
            }));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void publish(OutboxEvent event) throws ExecutionException, InterruptedException, TimeoutException {
        KafkaTemplate<String, String> template = kafka.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("payflow.kafka.enabled is true but no Kafka producer is configured");
        }
        ProducerRecord<String, String> record = new ProducerRecord<>(properties.getKafka().getTopic(),
                event.getAggregateId().toString(), event.getPayload());
        record.headers().add("fluxpay-event-id", event.getId().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("fluxpay-event-type", event.getEventType().getBytes(StandardCharsets.UTF_8));
        if (event.getMerchantId() != null) {
            record.headers().add("fluxpay-merchant-id", event.getMerchantId().toString().getBytes(StandardCharsets.UTF_8));
        }
        template.send(record).get(15, TimeUnit.SECONDS);
    }
}
