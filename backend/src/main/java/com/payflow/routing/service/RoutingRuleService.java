package com.payflow.routing.service;

import com.payflow.audit.service.AuditService;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.PaymentMethods;
import com.payflow.routing.domain.RoutingConditions;
import com.payflow.routing.domain.RoutingRule;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.domain.RuleConnector;
import com.payflow.routing.dto.RoutingRuleRequest;
import com.payflow.routing.dto.RoutingRuleResponse;
import com.payflow.routing.repository.RoutingRuleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class RoutingRuleService {

    private static final int MAX_RULES = 100;
    private static final Pattern METADATA_KEY = Pattern.compile("[A-Za-z0-9_.-]{1,40}");

    private final RoutingRuleRepository repository;
    private final AuditService audit;
    private final Clock clock;

    public RoutingRuleService(RoutingRuleRepository repository, AuditService audit, Clock clock) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RoutingRuleResponse> list(UUID merchantId) {
        return repository.findByMerchantIdOrderByPriorityAscCreatedAtAsc(merchantId).stream()
                .map(RoutingRuleResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public RoutingRuleResponse get(UUID merchantId, UUID id) {
        return RoutingRuleResponse.from(find(merchantId, id));
    }

    @Transactional
    public RoutingRuleResponse create(UUID merchantId, RoutingRuleRequest request) {
        if (repository.countByMerchantId(merchantId) >= MAX_RULES) {
            throw PayflowException.validation("An account can have at most " + MAX_RULES + " routing rules");
        }
        RoutingRule rule = new RoutingRule(merchantId, clock.instant());
        apply(rule, request);
        repository.save(rule);
        audit.record(merchantId, "routing_rule.created", "routing_rule", rule.getId(), summary(rule));
        return RoutingRuleResponse.from(rule);
    }

    @Transactional
    public RoutingRuleResponse update(UUID merchantId, UUID id, RoutingRuleRequest request) {
        RoutingRule rule = find(merchantId, id);
        if (request.version() != null && !request.version().equals(rule.getVersion())) {
            throw new PayflowException(ErrorCode.CONCURRENT_MODIFICATION, HttpStatus.CONFLICT,
                    "This rule was changed by someone else. Reload it and try again.");
        }
        apply(rule, request);
        repository.saveAndFlush(rule);
        audit.record(merchantId, "routing_rule.updated", "routing_rule", rule.getId(), summary(rule));
        return RoutingRuleResponse.from(rule);
    }

    @Transactional
    public void delete(UUID merchantId, UUID id) {
        RoutingRule rule = find(merchantId, id);
        repository.delete(rule);
        audit.record(merchantId, "routing_rule.deleted", "routing_rule", rule.getId(), Map.of("name", rule.getName()));
    }

    private RoutingRule find(UUID merchantId, UUID id) {
        return repository.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Routing rule"));
    }

    private void apply(RoutingRule rule, RoutingRuleRequest request) {
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty()) {
            throw PayflowException.validation("name is required");
        }
        RoutingStrategy strategy = Objects.requireNonNull(request.strategy(), "strategy");
        String description = request.description() == null || request.description().isBlank() ? null
                : request.description().strip();
        int priority = request.priority() == null ? 100 : request.priority();
        boolean enabled = request.enabled() == null || request.enabled();
        RoutingConditions conditions = normalize(request.conditions());
        List<RuleConnector> connectors = normalize(request.connectors(), strategy);
        rule.update(name, description, strategy, priority, enabled, conditions, connectors, clock.instant());
    }

    static RoutingConditions normalize(RoutingConditions conditions) {
        if (conditions == null) {
            return RoutingConditions.ANY;
        }
        Set<String> currencies = new LinkedHashSet<>();
        for (String currency : conditions.currencies()) {
            currencies.add(Money.normalizeCurrency(currency));
        }
        if (currencies.size() > 30) {
            throw PayflowException.validation("A rule can list at most 30 currencies");
        }
        Set<String> methods = new LinkedHashSet<>();
        for (String method : conditions.paymentMethods()) {
            String normalized = PaymentMethods.normalize(method);
            if (normalized != null) {
                methods.add(normalized);
            }
        }
        Long min = conditions.minAmount();
        Long max = conditions.maxAmount();
        if (min != null && (min < 1 || min > Money.MAX_AMOUNT_MINOR)) {
            throw PayflowException.validation("minAmount must be between 1 and " + Money.MAX_AMOUNT_MINOR);
        }
        if (max != null && (max < 1 || max > Money.MAX_AMOUNT_MINOR)) {
            throw PayflowException.validation("maxAmount must be between 1 and " + Money.MAX_AMOUNT_MINOR);
        }
        if (min != null && max != null && min > max) {
            throw PayflowException.validation("minAmount cannot be greater than maxAmount");
        }
        if ((min != null || max != null) && currencies.size() != 1) {
            throw PayflowException.validation("Amount conditions need exactly one currency, since amounts are in its minor units");
        }
        Map<String, String> metadata = new LinkedHashMap<>();
        if (conditions.metadata().size() > 10) {
            throw PayflowException.validation("A rule can match at most 10 metadata keys");
        }
        conditions.metadata().forEach((key, value) -> {
            if (key == null || !METADATA_KEY.matcher(key).matches()) {
                throw PayflowException.validation("Metadata keys may use letters, digits, '_', '-' and '.', up to 40 characters");
            }
            if (value == null || value.length() > 200) {
                throw PayflowException.validation("Metadata values must be set and at most 200 characters");
            }
            metadata.put(key, value);
        });
        return new RoutingConditions(List.copyOf(currencies), List.copyOf(methods), min, max, metadata);
    }

    static List<RuleConnector> normalize(List<RuleConnector> connectors, RoutingStrategy strategy) {
        if (connectors == null || connectors.isEmpty()) {
            return List.of();
        }
        List<RuleConnector> normalized = new ArrayList<>();
        Set<GatewayCode> seen = new LinkedHashSet<>();
        for (RuleConnector connector : connectors) {
            if (connector == null) {
                continue;
            }
            GatewayCode code = GatewayCode.find(connector.connector()).orElseThrow(() ->
                    PayflowException.validation("Unknown connector '" + connector.connector() + "'"));
            if (!seen.add(code)) {
                throw PayflowException.validation("Connector " + code.code() + " is listed twice");
            }
            int weight = connector.weightOrDefault();
            if (weight < 0 || weight > 100) {
                throw PayflowException.validation("Connector weights must be between 0 and 100");
            }
            normalized.add(new RuleConnector(code.code(), weight));
        }
        if (strategy == RoutingStrategy.WEIGHTED && normalized.stream().allMatch(c -> c.weightOrDefault() == 0)) {
            throw PayflowException.validation("A weighted rule needs at least one connector with a weight above 0");
        }
        return List.copyOf(normalized);
    }

    private static Map<String, Object> summary(RoutingRule rule) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", rule.getName());
        details.put("strategy", rule.getStrategy().name());
        details.put("priority", rule.getPriority());
        details.put("enabled", rule.isEnabled());
        details.put("conditions", rule.conditions().describe());
        details.put("connectors", rule.connectors().stream().map(RuleConnector::connector).toList());
        return details;
    }
}
