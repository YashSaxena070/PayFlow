package com.payflow.identity.repository;

import com.payflow.identity.domain.ApiCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiCredentialRepository extends JpaRepository<ApiCredential, UUID> {

    Optional<ApiCredential> findBySecretHash(String secretHash);

    List<ApiCredential> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId);

    Optional<ApiCredential> findByIdAndMerchantId(UUID id, UUID merchantId);

    /** Records key usage at most once per throttle window to avoid a write on every request. */
    @Modifying
    @Query("update ApiCredential a set a.lastUsedAt = :now where a.id = :id "
            + "and (a.lastUsedAt is null or a.lastUsedAt < :threshold)")
    int touch(@Param("id") UUID id, @Param("now") Instant now, @Param("threshold") Instant threshold);
}
