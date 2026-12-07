package com.payflow.notification.repository;

import com.payflow.common.persistence.Specs;
import com.payflow.notification.domain.DeliveryStatus;
import com.payflow.notification.domain.WebhookDelivery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID>,
        JpaSpecificationExecutor<WebhookDelivery> {

    @Query("""
            select d.id from WebhookDelivery d
             where d.status = com.payflow.notification.domain.DeliveryStatus.PENDING
               and d.nextAttemptAt <= :now
               and (d.lockedUntil is null or d.lockedUntil < :now)
             order by d.nextAttemptAt
            """)
    List<UUID> findDue(@Param("now") Instant now, Pageable pageable);

    @Modifying
    @Query("""
            update WebhookDelivery d set d.lockedUntil = :lockedUntil, d.claimToken = :token
             where d.id in :ids
               and d.status = com.payflow.notification.domain.DeliveryStatus.PENDING
               and (d.lockedUntil is null or d.lockedUntil < :now)
            """)
    int claim(@Param("ids") Collection<UUID> ids, @Param("token") UUID token,
              @Param("lockedUntil") Instant lockedUntil, @Param("now") Instant now);

    List<WebhookDelivery> findByClaimToken(UUID claimToken);

    Optional<WebhookDelivery> findByIdAndMerchantId(UUID id, UUID merchantId);

    boolean existsByEndpointIdAndEventId(UUID endpointId, UUID eventId);

    List<WebhookDelivery> findByEventIdAndMerchantIdOrderByCreatedAtAsc(UUID eventId, UUID merchantId);

    @Query("""
            select d.endpointId, d.status, count(d), max(d.lastAttemptAt) from WebhookDelivery d
             where d.merchantId = :merchantId and d.createdAt >= :since
             group by d.endpointId, d.status
            """)
    List<Object[]> statsSince(@Param("merchantId") UUID merchantId, @Param("since") Instant since);

    @Modifying
    @Query("delete from WebhookDelivery d where d.createdAt < :before and d.status <> com.payflow.notification.domain.DeliveryStatus.PENDING")
    int deleteFinishedBefore(@Param("before") Instant before);

    default Page<WebhookDelivery> search(UUID merchantId, UUID endpointId, DeliveryStatus status, UUID eventId,
                                         Pageable pageable) {
        return findAll(Specs.allOf(Specs.eq("merchantId", merchantId), Specs.eq("endpointId", endpointId),
                Specs.eq("status", status), Specs.eq("eventId", eventId)), pageable);
    }
}
