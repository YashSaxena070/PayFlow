package com.payflow.routing.repository;

import com.payflow.routing.domain.RoutingRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoutingRuleRepository extends JpaRepository<RoutingRule, UUID> {

    List<RoutingRule> findByMerchantIdOrderByPriorityAscCreatedAtAsc(UUID merchantId);

    List<RoutingRule> findByMerchantIdAndEnabledTrueOrderByPriorityAscCreatedAtAsc(UUID merchantId);

    Optional<RoutingRule> findByIdAndMerchantId(UUID id, UUID merchantId);

    long countByMerchantId(UUID merchantId);
}
