package com.payflow.provider.service;

import com.payflow.common.error.PayflowException;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.Provider;
import com.payflow.provider.repository.ProviderRepository;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Cached lookup of the gateway rows seeded by migrations (they never change at runtime). */
@Component
public class ProviderCatalog {

    private final ProviderRepository repository;
    private final Map<GatewayCode, Provider> byCode = new ConcurrentHashMap<>();
    private final Map<UUID, Provider> byId = new ConcurrentHashMap<>();

    public ProviderCatalog(ProviderRepository repository) {
        this.repository = repository;
    }

    public Provider provider(GatewayCode code) {
        load();
        Provider provider = byCode.get(code);
        if (provider == null) {
            throw PayflowException.notFound("Gateway " + code.code());
        }
        return provider;
    }

    public Optional<Provider> byId(UUID id) {
        load();
        return Optional.ofNullable(byId.get(id));
    }

    public GatewayCode codeOf(UUID providerId) {
        return byId(providerId).flatMap(p -> GatewayCode.find(p.getCode()))
                .orElseThrow(() -> new IllegalStateException("Unknown provider " + providerId));
    }

    private void load() {
        if (!byId.isEmpty()) {
            return;
        }
        synchronized (this) {
            if (!byId.isEmpty()) {
                return;
            }
            for (Provider provider : repository.findAll()) {
                byId.put(provider.getId(), provider);
                GatewayCode.find(provider.getCode()).ifPresent(code -> byCode.put(code, provider));
            }
        }
    }
}
