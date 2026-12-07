package com.payflow.refund.repository;

import com.payflow.common.persistence.Specs;
import com.payflow.refund.domain.Refund;
import com.payflow.refund.domain.RefundStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID>,
        JpaSpecificationExecutor<Refund> {

    Optional<Refund> findByIdAndMerchantId(UUID id, UUID merchantId);

    Optional<Refund> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    List<Refund> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    @Query("select r.paymentId from Refund r where r.id = :id")
    Optional<UUID> findPaymentIdById(@Param("id") UUID id);

    List<Refund> findByProviderCodeAndProviderRefundReference(String providerCode, String providerRefundReference);

    @Query("select coalesce(sum(r.amountMinor), 0) from Refund r where r.attemptId = :attemptId and r.status <> :excluded")
    long sumByAttemptExcludingStatus(@Param("attemptId") UUID attemptId, @Param("excluded") RefundStatus excluded);

    @Query("select r.id from Refund r where r.status = :status and r.updatedAt < :before order by r.updatedAt")
    List<UUID> findByStatusUpdatedBefore(@Param("status") RefundStatus status, @Param("before") Instant before,
                                         Pageable pageable);

    @Query("select r.id from Refund r where r.status = :status and r.createdAt < :before order by r.createdAt")
    List<UUID> findByStatusCreatedBefore(@Param("status") RefundStatus status, @Param("before") Instant before,
                                         Pageable pageable);

    @Query("select r.id from Refund r where r.merchantId = :merchantId and r.status = :status order by r.updatedAt")
    List<UUID> findIdsByMerchantAndStatus(@Param("merchantId") UUID merchantId, @Param("status") RefundStatus status,
                                          Pageable pageable);

    default Page<Refund> search(UUID merchantId, RefundStatus status, UUID paymentId, Pageable pageable) {
        return findAll(Specs.allOf(Specs.eq("merchantId", merchantId), Specs.eq("status", status),
                Specs.eq("paymentId", paymentId)), pageable);
    }
}
