package com.payflow.provider.repository;

import com.payflow.provider.domain.MerchantConnector;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerchantConnectorRepository extends JpaRepository<MerchantConnector, UUID> {

    List<MerchantConnector> findByMerchantId(UUID merchantId);

    Optional<MerchantConnector> findByMerchantIdAndProviderId(UUID merchantId, UUID providerId);

    Optional<MerchantConnector> findByIdAndMerchantId(UUID id, UUID merchantId);
}
