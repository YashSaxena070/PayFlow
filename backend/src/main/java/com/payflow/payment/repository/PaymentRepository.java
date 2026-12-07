package com.payflow.payment.repository;

import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID>, JpaSpecificationExecutor<Payment> {

    Optional<Payment> findByIdAndMerchantId(UUID id, UUID merchantId);

    Optional<Payment> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    /** Serializes every state change of one payment (webhooks, polling, customer actions, refunds). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> lockById(@Param("id") UUID id);

    @Query("select p.id from Payment p where p.status in :statuses and p.expiresAt <= :now order by p.expiresAt")
    List<UUID> findExpired(@Param("statuses") Collection<PaymentStatus> statuses, @Param("now") Instant now,
                           Pageable pageable);

    @Query("select p.id from Payment p where p.merchantId = :merchantId and p.status in :statuses order by p.updatedAt")
    List<UUID> findIdsByMerchantAndStatuses(@Param("merchantId") UUID merchantId,
                                            @Param("statuses") Collection<PaymentStatus> statuses, Pageable pageable);

    @Query("select p.id from Payment p where p.status = :status and p.updatedAt < :before order by p.updatedAt")
    List<UUID> findByStatusUpdatedBefore(@Param("status") PaymentStatus status, @Param("before") Instant before,
                                         Pageable pageable);
}
