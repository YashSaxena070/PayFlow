package com.payflow.reconciliation.repository;

import com.payflow.common.persistence.Specs;
import com.payflow.reconciliation.domain.CaseType;
import com.payflow.reconciliation.domain.ReconciliationCase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReconciliationCaseRepository extends JpaRepository<ReconciliationCase, UUID>,
        JpaSpecificationExecutor<ReconciliationCase> {

    Optional<ReconciliationCase> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<ReconciliationCase> findByPaymentIdOrderByCreatedAtDesc(UUID paymentId);

    List<ReconciliationCase> findByAttemptIdAndCaseTypeAndCaseStatus(UUID attemptId, CaseType caseType, String caseStatus);

    List<ReconciliationCase> findByRefundIdAndCaseTypeAndCaseStatus(UUID refundId, CaseType caseType, String caseStatus);

    long countByMerchantIdAndCaseStatus(UUID merchantId, String caseStatus);

    boolean existsByAttemptIdAndCaseType(UUID attemptId, CaseType caseType);

    boolean existsByRefundIdAndCaseType(UUID refundId, CaseType caseType);

    @Query("select c.caseType, count(c) from ReconciliationCase c where c.merchantId = :merchantId and c.caseStatus = :status group by c.caseType")
    List<Object[]> countByType(@Param("merchantId") UUID merchantId, @Param("status") String status);

    default Page<ReconciliationCase> search(UUID merchantId, String status, CaseType type, UUID paymentId,
                                            Pageable pageable) {
        return findAll(Specs.allOf(Specs.eq("merchantId", merchantId), Specs.eq("caseStatus", status),
                Specs.eq("caseType", type), Specs.eq("paymentId", paymentId)), pageable);
    }
}
