package com.payflow.provider.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * One circuit breaker per gateway. Only availability failures (timeouts, connection errors, 5xx, 429) count;
 * declines and bad credentials do not. While a breaker is open the router skips that gateway.
 */
@Component
public class GatewayCircuitBreakers {

    private final CircuitBreakerRegistry registry;

    public GatewayCircuitBreakers(PayflowProperties properties) {
        PayflowProperties.CircuitBreaker config = properties.getGateway().getCircuitBreaker();
        CircuitBreakerConfig breakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(config.getSlidingWindowSize())
                .minimumNumberOfCalls(config.getMinimumNumberOfCalls())
                .failureRateThreshold(config.getFailureRateThreshold())
                .waitDurationInOpenState(config.getWaitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(config.getPermittedCallsInHalfOpenState())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordException(e -> e instanceof GatewayException g && g.kind().countsTowardsCircuit())
                .ignoreException(e -> !(e instanceof GatewayException g) || !g.kind().countsTowardsCircuit())
                .build();
        this.registry = CircuitBreakerRegistry.of(breakerConfig);
    }

    public <T> T call(GatewayCode gateway, Supplier<T> call) {
        CircuitBreaker breaker = registry.circuitBreaker(gateway.code());
        try {
            return breaker.executeSupplier(call);
        } catch (CallNotPermittedException e) {
            throw new GatewayException(gateway, GatewayErrorKind.CIRCUIT_OPEN,
                    gateway.code() + " is temporarily skipped after repeated failures");
        }
    }

    public void run(GatewayCode gateway, Runnable call) {
        call(gateway, () -> {
            call.run();
            return null;
        });
    }

    public boolean isOpen(GatewayCode gateway) {
        return registry.circuitBreaker(gateway.code()).getState() == CircuitBreaker.State.OPEN;
    }

    public State state(GatewayCode gateway) {
        CircuitBreaker breaker = registry.circuitBreaker(gateway.code());
        CircuitBreaker.Metrics metrics = breaker.getMetrics();
        return new State(breaker.getState().name(), metrics.getFailureRate(), metrics.getNumberOfBufferedCalls());
    }

    /** failureRate is -1 until the minimum number of calls has been recorded. */
    public record State(String state, float failureRate, int recentCalls) {
    }
}
