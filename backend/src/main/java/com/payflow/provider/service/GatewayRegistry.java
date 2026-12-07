package com.payflow.provider.service;

import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.spi.PaymentGateway;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class GatewayRegistry {

    private final Map<GatewayCode, PaymentGateway> gateways = new EnumMap<>(GatewayCode.class);

    public GatewayRegistry(List<PaymentGateway> implementations) {
        for (PaymentGateway gateway : implementations) {
            gateways.put(gateway.code(), gateway);
        }
        for (GatewayCode code : GatewayCode.values()) {
            if (!gateways.containsKey(code)) {
                throw new IllegalStateException("No adapter registered for gateway " + code.code());
            }
        }
    }

    public PaymentGateway get(GatewayCode code) {
        return gateways.get(code);
    }

    public List<PaymentGateway> all() {
        return List.copyOf(gateways.values());
    }
}
