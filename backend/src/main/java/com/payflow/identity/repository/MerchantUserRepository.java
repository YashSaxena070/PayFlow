package com.payflow.identity.repository;

import com.payflow.identity.domain.MerchantUser;
import com.payflow.identity.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerchantUserRepository extends JpaRepository<MerchantUser, UUID> {

    @Query("select mu from MerchantUser mu join fetch mu.user u join fetch mu.merchant m "
            + "where m.id = :merchantId and u.id = :userId")
    Optional<MerchantUser> findMembership(@Param("merchantId") UUID merchantId, @Param("userId") UUID userId);

    @Query("select mu from MerchantUser mu join fetch mu.merchant m where mu.user.id = :userId order by mu.createdAt asc")
    List<MerchantUser> findByUserId(@Param("userId") UUID userId);

    @Query("select mu from MerchantUser mu join fetch mu.user u where mu.merchant.id = :merchantId order by mu.createdAt asc")
    List<MerchantUser> findByMerchantId(@Param("merchantId") UUID merchantId);

    @Query("select mu from MerchantUser mu join fetch mu.user u where mu.id = :id and mu.merchant.id = :merchantId")
    Optional<MerchantUser> findByIdAndMerchantId(@Param("id") UUID id, @Param("merchantId") UUID merchantId);

    @Query("select count(mu) from MerchantUser mu where mu.merchant.id = :merchantId and mu.role = :role "
            + "and mu.user.status = com.payflow.identity.domain.User.Status.ACTIVE")
    long countActiveByMerchantIdAndRole(@Param("merchantId") UUID merchantId, @Param("role") Role role);
}
