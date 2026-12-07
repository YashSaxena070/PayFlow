package com.payflow.notification.repository;

import com.payflow.notification.domain.WebhookEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    List<WebhookEndpoint> findByMerchantIdOrderByCreatedAtAsc(UUID merchantId);

    List<WebhookEndpoint> findByMerchantIdAndEnabledTrue(UUID merchantId);

    Optional<WebhookEndpoint> findByIdAndMerchantId(UUID id, UUID merchantId);

    long countByMerchantId(UUID merchantId);
}
