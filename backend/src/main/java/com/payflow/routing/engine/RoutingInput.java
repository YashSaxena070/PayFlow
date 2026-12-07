package com.payflow.routing.engine;

import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.CustomerInfo;

import java.util.Map;
import java.util.Set;

/**
 * What the router knows about a payment.
 *
 * @param requestedConnector connector named explicitly in the API call; rules are skipped when set
 * @param previouslyTried    connectors earlier attempts of the same payment used; they move to the end
 */
public record RoutingInput(
        long amountMinor,
        String currency,
        String paymentMethod,
        CustomerInfo customer,
        Map<String, String> metadata,
        GatewayCode requestedConnector,
        Set<GatewayCode> previouslyTried
) {
    public RoutingInput {
        metadata = metadata == null ? Map.of() : metadata;
        previouslyTried = previouslyTried == null ? Set.of() : previouslyTried;
    }
}
