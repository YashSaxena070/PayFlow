package com.payflow.payment.service;

import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.service.ConnectorService;
import com.payflow.provider.service.GatewayCircuitBreakers;
import com.payflow.provider.service.GatewayRegistry;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.provider.spi.AttemptRef;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.PaymentGateway;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** Resolves the adapter and credentials for an existing attempt and calls the gateway through its circuit breaker. */
@Component
public class GatewayInvoker {

    private final GatewayRegistry registry;
    private final GatewayCircuitBreakers breakers;
    private final ConnectorService connectors;
    private final ProviderCatalog catalog;

    public GatewayInvoker(GatewayRegistry registry, GatewayCircuitBreakers breakers, ConnectorService connectors,
                          ProviderCatalog catalog) {
        this.registry = registry;
        this.breakers = breakers;
        this.connectors = connectors;
        this.catalog = catalog;
    }

    public GatewayCode codeOf(PaymentAttempt attempt) {
        return catalog.codeOf(attempt.getProviderId());
    }

    public PaymentGateway adapter(GatewayCode code) {
        return registry.get(code);
    }

    /** Same credentials the attempt was created with (merchant's own or the platform account). */
    public GatewayContext contextFor(Payment payment, PaymentAttempt attempt) {
        return connectors.contextFor(payment.getMerchantId(), codeOf(attempt), attempt.getConnectorId(),
                attempt.getCredentialSource());
    }

    public static AttemptRef ref(Payment payment, PaymentAttempt attempt) {
        return new AttemptRef(payment.getId(), attempt.getId(), attempt.getProviderReference(),
                attempt.getProviderTransactionId(), attempt.getAmountMinor(), payment.getCurrency());
    }

    public <T> T call(GatewayCode code, Supplier<T> call) {
        return breakers.call(code, call);
    }
}
