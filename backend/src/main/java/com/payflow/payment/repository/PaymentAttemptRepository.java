package com.payflow.payment.repository;

import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.PaymentAttempt;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

    List<PaymentAttempt> findByPaymentIdOrderByAttemptNumberAsc(UUID paymentId);

    List<PaymentAttempt> findByPaymentIdInOrderByAttemptNumberAsc(Collection<UUID> paymentIds);

    List<PaymentAttempt> findByProviderIdAndProviderReference(UUID providerId, String providerReference);

    List<PaymentAttempt> findByProviderIdAndProviderTransactionId(UUID providerId, String providerTransactionId);

    @Query("""
            select a.id from PaymentAttempt a
             where a.status in :statuses and a.updatedAt < :before
             order by a.updatedAt
            """)
    List<UUID> findActiveNotUpdatedSince(@Param("statuses") Collection<AttemptStatus> statuses,
                                         @Param("before") Instant before, Pageable pageable);

    @Query("select a.id from PaymentAttempt a where a.status = :status and a.submittedAt < :before order by a.submittedAt")
    List<UUID> findByStatusSubmittedBefore(@Param("status") AttemptStatus status, @Param("before") Instant before,
                                           Pageable pageable);
}
