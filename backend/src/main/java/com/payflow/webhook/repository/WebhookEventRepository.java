package com.payflow.webhook.repository;

import com.payflow.common.persistence.Specs;
import com.payflow.webhook.domain.WebhookEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID>,
        JpaSpecificationExecutor<WebhookEvent> {

    Optional<WebhookEvent> findByProviderIdAndProviderEventId(UUID providerId, String providerEventId);

    Optional<WebhookEvent> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<WebhookEvent> findByPaymentIdOrderByReceivedAtAsc(UUID paymentId);

    default Page<WebhookEvent> search(UUID merchantId, UUID providerId, String status, UUID paymentId,
                                      Pageable pageable) {
        return findAll(Specs.allOf(Specs.eq("merchantId", merchantId), Specs.eq("providerId", providerId),
                Specs.eq("processingStatus", status), Specs.eq("paymentId", paymentId)), pageable);
    }
}
