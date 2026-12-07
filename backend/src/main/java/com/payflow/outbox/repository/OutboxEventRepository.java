package com.payflow.outbox.repository;

import com.payflow.common.persistence.Specs;
import com.payflow.outbox.domain.OutboxEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID>,
        JpaSpecificationExecutor<OutboxEvent> {

    @Query("""
            select e.id from OutboxEvent e
             where e.publishedAt is null
               and (e.nextAttemptAt is null or e.nextAttemptAt <= :now)
               and (e.lockedUntil is null or e.lockedUntil < :now)
             order by e.occurredAt
            """)
    List<UUID> findDue(@Param("now") Instant now, Pageable pageable);

    @Modifying
    @Query("""
            update OutboxEvent e set e.lockedUntil = :lockedUntil, e.claimToken = :token
             where e.id in :ids and e.publishedAt is null and (e.lockedUntil is null or e.lockedUntil < :now)
            """)
    int claim(@Param("ids") List<UUID> ids, @Param("token") UUID token, @Param("lockedUntil") Instant lockedUntil,
              @Param("now") Instant now);

    List<OutboxEvent> findByClaimTokenOrderByOccurredAtAsc(UUID claimToken);

    Optional<OutboxEvent> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<OutboxEvent> findByAggregateIdOrderByOccurredAtAsc(UUID aggregateId);

    @Modifying
    @Query("delete from OutboxEvent e where e.publishedAt is not null and e.publishedAt < :before")
    int deletePublishedBefore(@Param("before") Instant before);

    default Page<OutboxEvent> search(UUID merchantId, String type, UUID aggregateId, Pageable pageable) {
        return findAll(Specs.allOf(Specs.eq("merchantId", merchantId), Specs.eq("eventType", type),
                Specs.eq("aggregateId", aggregateId)), pageable);
    }
}
