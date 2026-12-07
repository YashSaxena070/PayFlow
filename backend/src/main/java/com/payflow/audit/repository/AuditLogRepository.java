package com.payflow.audit.repository;

import com.payflow.audit.domain.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    @Query("select a from AuditLog a where a.merchantId = :merchantId "
            + "and (:action is null or a.action = :action) "
            + "and (:resourceType is null or a.resourceType = :resourceType) "
            + "and (:resourceId is null or a.resourceId = :resourceId)")
    Page<AuditLog> search(@Param("merchantId") UUID merchantId, @Param("action") String action,
                          @Param("resourceType") String resourceType, @Param("resourceId") String resourceId,
                          Pageable pageable);
}
