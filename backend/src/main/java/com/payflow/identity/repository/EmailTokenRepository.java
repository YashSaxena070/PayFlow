package com.payflow.identity.repository;

import com.payflow.identity.domain.EmailToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface EmailTokenRepository extends JpaRepository<EmailToken, UUID> {

    Optional<EmailToken> findByTokenHashAndPurpose(String tokenHash, String purpose);

    long countByUserIdAndPurposeAndCreatedAtAfter(UUID userId, String purpose, Instant after);

    @Modifying
    @Query("update EmailToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose and t.usedAt is null")
    int invalidateAll(@Param("userId") UUID userId, @Param("purpose") String purpose, @Param("now") Instant now);
}
