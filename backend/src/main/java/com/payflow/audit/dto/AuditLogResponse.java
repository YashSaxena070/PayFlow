package com.payflow.audit.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.audit.domain.AuditLog;
import com.payflow.common.json.Json;

import java.time.Instant;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        String action,
        String resourceType,
        String resourceId,
        String actorType,
        UUID actorId,
        String actorLabel,
        String ipAddress,
        String correlationId,
        JsonNode metadata,
        Instant createdAt
) {
    public static AuditLogResponse from(AuditLog log) {
        JsonNode metadata = Json.tree(log.getMetadataRedacted());
        return new AuditLogResponse(log.getId(), log.getAction(), log.getResourceType(), log.getResourceId(),
                log.getActorType(), log.getActorId(), log.getActorLabel(), log.getIpAddress(), log.getCorrelationId(),
                metadata.isMissingNode() ? null : metadata, log.getCreatedAt());
    }
}
