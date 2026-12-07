package com.payflow.routing.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ConnectorService;
import com.payflow.provider.service.GatewayCircuitBreakers;
import com.payflow.provider.service.GatewayRegistry;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.routing.domain.RoutingRule;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleDefinition;
import com.payflow.routing.engine.ConnectorStats;
import com.payflow.routing.engine.RoutingDecision;
import com.payflow.routing.engine.RoutingEngine;
import com.payflow.routing.engine.RoutingInput;
import com.payflow.routing.repository.RoutingRuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Loads the merchant's connectors, rules, circuit states and statistics, and asks the engine for a route. */
@Service
public class RoutingService {

    private final ConnectorService connectors;
    private final RoutingRuleRepository rules;
    private final GatewayCircuitBreakers breakers;
    private final ConnectorStatsService stats;
    private final RoutingEngine engine;

    public RoutingService(ConnectorService connectors, RoutingRuleRepository rules, GatewayRegistry registry,
                          GatewayCircuitBreakers breakers, ConnectorStatsService stats, PayflowProperties properties) {
        this.connectors = connectors;
        this.rules = rules;
        this.breakers = breakers;
        this.stats = stats;
        PayflowProperties.Routing routing = properties.getRouting();
        this.engine = new RoutingEngine(code -> registry.get(code).descriptor(), new Random(),
                routing.getSuccessRateExplorationPercent(), routing.getSuccessRateMinSamples());
    }

    /** Connector rows may be created on first use, so this runs in a read-write transaction. */
    @Transactional
    public RoutingDecision decide(UUID merchantId, RoutingInput input) {
        List<ResolvedConnector> resolved = connectors.resolveAll(merchantId);
        List<RuleDefinition> definitions = rules.findByMerchantIdAndEnabledTrueOrderByPriorityAscCreatedAtAsc(merchantId)
                .stream().map(RoutingRule::definition).toList();
        Set<GatewayCode> open = resolved.stream().map(ResolvedConnector::code).filter(breakers::isOpen)
                .collect(Collectors.toSet());
        boolean needsStats = definitions.stream().anyMatch(d -> d.strategy() == RoutingStrategy.SUCCESS_RATE);
        Map<GatewayCode, ConnectorStats> connectorStats = needsStats ? stats.stats(merchantId) : Map.of();
        return engine.decide(input, resolved, definitions, open, connectorStats);
    }
}
