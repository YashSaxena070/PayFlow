package com.payflow.routing.controller;

import com.payflow.common.dto.ApiResponse;
import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.PaymentMethods;
import com.payflow.provider.service.GatewayRegistry;
import com.payflow.routing.domain.RoutingStrategy;
import com.payflow.routing.dto.RoutingDecisionResponse;
import com.payflow.routing.dto.RoutingRuleRequest;
import com.payflow.routing.dto.RoutingRuleResponse;
import com.payflow.routing.dto.SimulateRoutingRequest;
import com.payflow.routing.dto.StrategyResponse;
import com.payflow.routing.engine.RoutingInput;
import com.payflow.routing.service.RoutingRuleService;
import com.payflow.routing.service.RoutingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/routing")
@Tag(name = "Routing")
public class RoutingController {

    private final RoutingRuleService rules;
    private final RoutingService routing;
    private final GatewayRegistry registry;

    public RoutingController(RoutingRuleService rules, RoutingService routing, GatewayRegistry registry) {
        this.rules = rules;
        this.routing = routing;
        this.registry = registry;
    }

    @GetMapping("/strategies")
    @PreAuthorize("hasAuthority('routing:read')")
    @Operation(summary = "Routing strategies a rule can use")
    public ApiResponse<List<StrategyResponse>> strategies() {
        return ApiResponse.of(Arrays.stream(RoutingStrategy.values())
                .map(s -> new StrategyResponse(s.name(), s.label(), s.description())).toList(), CorrelationIdContext.get());
    }

    @GetMapping("/rules")
    @PreAuthorize("hasAuthority('routing:read')")
    @Operation(summary = "List routing rules in evaluation order")
    public ApiResponse<List<RoutingRuleResponse>> list() {
        return ApiResponse.of(rules.list(CurrentPrincipal.merchantId()), CorrelationIdContext.get());
    }

    @GetMapping("/rules/{id}")
    @PreAuthorize("hasAuthority('routing:read')")
    public ApiResponse<RoutingRuleResponse> get(@PathVariable UUID id) {
        return ApiResponse.of(rules.get(CurrentPrincipal.merchantId(), id), CorrelationIdContext.get());
    }

    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('routing:manage')")
    @Operation(summary = "Create a routing rule")
    public ApiResponse<RoutingRuleResponse> create(@Valid @RequestBody RoutingRuleRequest request) {
        return ApiResponse.of(rules.create(CurrentPrincipal.merchantId(), request), CorrelationIdContext.get());
    }

    @PutMapping("/rules/{id}")
    @PreAuthorize("hasAuthority('routing:manage')")
    @Operation(summary = "Replace a routing rule")
    public ApiResponse<RoutingRuleResponse> update(@PathVariable UUID id, @Valid @RequestBody RoutingRuleRequest request) {
        return ApiResponse.of(rules.update(CurrentPrincipal.merchantId(), id, request), CorrelationIdContext.get());
    }

    @DeleteMapping("/rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('routing:manage')")
    public void delete(@PathVariable UUID id) {
        rules.delete(CurrentPrincipal.merchantId(), id);
    }

    @PostMapping("/simulate")
    @PreAuthorize("hasAuthority('routing:read')")
    @Operation(summary = "Show where a payment would be routed, without creating it")
    public ApiResponse<RoutingDecisionResponse> simulate(@Valid @RequestBody SimulateRoutingRequest request) {
        String currency = Money.normalizeCurrency(request.currency());
        if (request.amount() > Money.MAX_AMOUNT_MINOR) {
            throw PayflowException.validation("amount is too large");
        }
        GatewayCode requested = request.connector() == null || request.connector().isBlank() ? null
                : GatewayCode.find(request.connector())
                .orElseThrow(() -> PayflowException.validation("Unknown connector '" + request.connector() + "'"));
        RoutingInput input = new RoutingInput(request.amount(), currency, PaymentMethods.normalize(request.paymentMethod()),
                request.customer(), request.metadata(), requested, Set.of());
        return ApiResponse.of(RoutingDecisionResponse.from(routing.decide(CurrentPrincipal.merchantId(), input), registry),
                CorrelationIdContext.get());
    }
}
