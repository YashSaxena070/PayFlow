package com.payflow.outbox.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.common.json.Json;
import com.payflow.outbox.domain.OutboxEvent;
import com.payflow.outbox.repository.OutboxEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Writes events in the caller's transaction so state changes and their events commit or roll back together. */
@Service
public class OutboxService {

    public static final String API_VERSION = "2026-12-01";

    private final OutboxEventRepository repository;
    private final OutboxKick kick;
    private final Clock clock;

    public OutboxService(OutboxEventRepository repository, OutboxKick kick, Clock clock) {
        this.repository = repository;
        this.kick = kick;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent record(UUID merchantId, String aggregateType, UUID aggregateId, String eventType, Object object) {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        ObjectNode envelope = Json.object();
        envelope.put("id", id.toString());
        envelope.put("type", eventType);
        envelope.put("apiVersion", API_VERSION);
        envelope.put("createdAt", now.toString());
        envelope.put("merchantId", merchantId == null ? null : merchantId.toString());
        envelope.putObject("data").set("object", Json.mapper().valueToTree(object));
        OutboxEvent saved = repository.save(new OutboxEvent(id, merchantId, aggregateType, aggregateId, eventType,
                Json.write(envelope), now));
        kick.afterCommit();
        return saved;
    }
}
