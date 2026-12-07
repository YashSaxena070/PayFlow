package com.payflow.provider.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.payflow.audit.service.AuditService;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.SecretCipher;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.merchant.service.MerchantCreatedEvent;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.MerchantConnector;
import com.payflow.provider.domain.Provider;
import com.payflow.provider.dto.ConnectorResponse;
import com.payflow.provider.dto.ConnectorVerificationResponse;
import com.payflow.provider.dto.UpdateConnectorRequest;
import com.payflow.provider.repository.MerchantConnectorRepository;
import com.payflow.provider.spi.CredentialField;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.GatewayDescriptor;
import com.payflow.provider.spi.GatewayException;
import com.payflow.provider.spi.PaymentGateway;
import com.payflow.provider.spi.VerificationResult;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Merchant gateway connectors: credentials (encrypted), enablement, routing priority and weight. */
@Service
public class ConnectorService {

    private static final Map<GatewayCode, Integer> DEFAULT_PRIORITY = new EnumMap<>(Map.of(
            GatewayCode.STRIPE, 10, GatewayCode.RAZORPAY, 20, GatewayCode.CASHFREE, 30,
            GatewayCode.PAYU, 40, GatewayCode.ADYEN, 50));

    private final MerchantConnectorRepository repository;
    private final ProviderCatalog catalog;
    private final GatewayRegistry registry;
    private final PlatformCredentials platform;
    private final SecretCipher cipher;
    private final GatewayCircuitBreakers breakers;
    private final AuditService audit;
    private final PayflowProperties properties;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public ConnectorService(MerchantConnectorRepository repository, ProviderCatalog catalog, GatewayRegistry registry,
                            PlatformCredentials platform, SecretCipher cipher, GatewayCircuitBreakers breakers,
                            AuditService audit, PayflowProperties properties, TransactionTemplate transactions,
                            Clock clock) {
        this.repository = repository;
        this.catalog = catalog;
        this.registry = registry;
        this.platform = platform;
        this.cipher = cipher;
        this.breakers = breakers;
        this.audit = audit;
        this.properties = properties;
        this.transactions = transactions;
        this.clock = clock;
    }

    @EventListener
    public void onMerchantCreated(MerchantCreatedEvent event) {
        ensureConnectors(event.merchantId());
    }

    /** Creates the merchant's connector rows on first use; gateways with platform credentials start enabled. */
    @Transactional
    public List<MerchantConnector> ensureConnectors(UUID merchantId) {
        List<MerchantConnector> rows = new ArrayList<>(repository.findByMerchantId(merchantId));
        Set<UUID> present = rows.stream().map(MerchantConnector::getProviderId).collect(Collectors.toSet());
        for (GatewayCode code : GatewayCode.values()) {
            Provider provider = catalog.provider(code);
            if (present.contains(provider.getId())) {
                continue;
            }
            Map<String, String> platformCredentials = platform.credentials(code);
            ConnectorMode mode = platformMode(code, platformCredentials);
            boolean usable = missingRequired(registry.get(code).descriptor(), platformCredentials).isEmpty()
                    && modeAllowed(mode);
            boolean enabled = usable && properties.getConnectors().isAutoEnablePlatformConnectors();
            rows.add(repository.save(new MerchantConnector(merchantId, provider.getId(), enabled,
                    DEFAULT_PRIORITY.get(code), 100, mode, clock.instant())));
        }
        return rows;
    }

    /** All five connectors with effective credentials, for routing. */
    @Transactional
    public List<ResolvedConnector> resolveAll(UUID merchantId) {
        return ensureConnectors(merchantId).stream().map(this::resolve)
                .sorted(Comparator.comparingInt(ResolvedConnector::priority).thenComparing(r -> r.code().ordinal()))
                .toList();
    }

    @Transactional
    public ResolvedConnector resolve(UUID merchantId, GatewayCode code) {
        return resolve(row(merchantId, code));
    }

    @Transactional
    public List<ConnectorResponse> list(UUID merchantId) {
        return resolveAll(merchantId).stream().map(r -> toResponse(r, row(merchantId, r.code()))).toList();
    }

    @Transactional
    public ConnectorResponse get(UUID merchantId, String code) {
        GatewayCode gateway = parse(code);
        MerchantConnector row = row(merchantId, gateway);
        return toResponse(resolve(row), row);
    }

    @Transactional
    public ConnectorResponse update(UUID merchantId, String code, UpdateConnectorRequest request) {
        GatewayCode gateway = parse(code);
        PaymentGateway adapter = registry.get(gateway);
        GatewayDescriptor descriptor = adapter.descriptor();
        MerchantConnector row = row(merchantId, gateway);
        Map<String, Object> changes = new LinkedHashMap<>();

        if (request.credentials() != null && !request.credentials().isEmpty()) {
            Set<String> allowed = descriptor.credentialFields().stream().map(CredentialField::key).collect(Collectors.toSet());
            for (String key : request.credentials().keySet()) {
                if (!allowed.contains(key)) {
                    throw PayflowException.validation("Unknown credential field '" + key + "' for " + gateway.code()
                            + ". Expected: " + String.join(", ", allowed));
                }
            }
            Map<String, String> merged = new LinkedHashMap<>(row.hasOwnCredentials() ? decrypt(row) : Map.of());
            request.credentials().forEach((key, value) -> {
                if (value != null && !value.isBlank()) {
                    merged.put(key, value.strip());
                }
            });
            List<String> placeholders = merged.entrySet().stream()
                    .filter(e -> CredentialValues.isPlaceholder(e.getValue())).map(Map.Entry::getKey).toList();
            if (!placeholders.isEmpty()) {
                throw PayflowException.validation("These values look like placeholders, not real credentials: "
                        + String.join(", ", placeholders));
            }
            List<String> missing = missingRequired(descriptor, merged);
            if (!missing.isEmpty()) {
                throw PayflowException.validation("Missing required credentials: " + String.join(", ", missing));
            }
            ConnectorMode mode = adapter.inferMode(merged, request.mode() != null ? request.mode() : row.getMode());
            if (!modeAllowed(mode)) {
                throw new PayflowException(ErrorCode.CONNECTOR_MODE_NOT_ALLOWED);
            }
            row.setMode(mode);
            row.setCredentialsCiphertext(cipher.encrypt(Json.write(merged), cipherContext(merchantId, gateway)));
            row.setCredentialsHint(adapter.credentialHint(merged));
            if (request.enabled() == null) {
                row.setEnabled(true);
            }
            changes.put("credentials", "updated");
            changes.put("mode", mode.name());
        } else if (request.mode() != null && !descriptor.modeFromCredentials()) {
            if (!modeAllowed(request.mode())) {
                throw new PayflowException(ErrorCode.CONNECTOR_MODE_NOT_ALLOWED);
            }
            row.setMode(request.mode());
            changes.put("mode", request.mode().name());
        }
        if (request.enabled() != null) {
            if (request.enabled() && !resolve(row).configured()) {
                throw new PayflowException(ErrorCode.CONNECTOR_NOT_CONFIGURED, "Add working credentials for "
                        + descriptor.displayName() + " before enabling it: " + resolve(row).unavailableReason());
            }
            row.setEnabled(request.enabled());
            changes.put("enabled", request.enabled());
        }
        if (request.priority() != null) {
            row.setPriority(request.priority());
            changes.put("priority", request.priority());
        }
        if (request.weight() != null) {
            row.setWeight(request.weight());
            changes.put("weight", request.weight());
        }
        row.setUpdatedAt(clock.instant());
        audit.record(merchantId, "connector.updated", "connector", gateway.code(), changes);
        return toResponse(resolve(row), row);
    }

    @Transactional
    public ConnectorResponse removeCredentials(UUID merchantId, String code) {
        GatewayCode gateway = parse(code);
        MerchantConnector row = row(merchantId, gateway);
        row.setCredentialsCiphertext(null);
        row.setCredentialsHint(null);
        ResolvedConnector resolved = resolve(row);
        if (!resolved.configured()) {
            row.setEnabled(false);
        }
        row.setUpdatedAt(clock.instant());
        audit.record(merchantId, "connector.credentials_removed", "connector", gateway.code(), null);
        return toResponse(resolve(row), row);
    }

    /** Calls the gateway with the effective credentials. Runs outside any database transaction. */
    public ConnectorVerificationResponse verify(UUID merchantId, String code) {
        GatewayCode gateway = parse(code);
        ResolvedConnector resolved = transactions.execute(status -> resolve(row(merchantId, gateway)));
        Instant checkedAt = clock.instant();
        if (resolved == null || resolved.source() == CredentialSource.NONE) {
            return new ConnectorVerificationResponse(gateway.code(), false, "No credentials to test. Add them first.",
                    null, CredentialSource.NONE.name(), 0, checkedAt);
        }
        if (resolved.unavailableReason() != null && resolved.credentials().isEmpty()) {
            return new ConnectorVerificationResponse(gateway.code(), false, resolved.unavailableReason(),
                    resolved.mode().name(), resolved.source().name(), 0, checkedAt);
        }
        long started = System.nanoTime();
        VerificationResult result;
        try {
            result = registry.get(gateway).verifyCredentials(resolved.context());
        } catch (GatewayException e) {
            result = VerificationResult.failed(e.getMessage());
        }
        long latency = (System.nanoTime() - started) / 1_000_000;
        boolean valid = result.valid();
        transactions.executeWithoutResult(status -> audit.record(merchantId, "connector.verified", "connector",
                gateway.code(), Map.of("valid", valid)));
        return new ConnectorVerificationResponse(gateway.code(), result.valid(), result.message(), resolved.mode().name(),
                resolved.source().name(), latency, checkedAt);
    }

    /**
     * Context for operating on an existing attempt or refund: the same credential source the attempt was created
     * with, so a payment taken on the platform account is refunded through the platform account.
     */
    @Transactional
    public GatewayContext contextFor(UUID merchantId, GatewayCode code, UUID connectorId, CredentialSource source) {
        if (source == CredentialSource.PLATFORM) {
            Map<String, String> credentials = platform.credentials(code);
            if (credentials.isEmpty()) {
                throw new PayflowException(ErrorCode.CONNECTOR_NOT_CONFIGURED,
                        "The platform credentials this payment was made with are no longer configured");
            }
            return new GatewayContext(merchantId, connectorId, code, platformMode(code, credentials), credentials,
                    CredentialSource.PLATFORM);
        }
        MerchantConnector row = connectorId != null
                ? repository.findByIdAndMerchantId(connectorId, merchantId).orElseGet(() -> row(merchantId, code))
                : row(merchantId, code);
        ResolvedConnector resolved = resolve(row);
        if (resolved.source() == CredentialSource.NONE || resolved.credentials().isEmpty()) {
            throw new PayflowException(ErrorCode.CONNECTOR_NOT_CONFIGURED,
                    registry.get(code).descriptor().displayName() + " credentials are not configured");
        }
        return resolved.context();
    }

    /** Verification context for a webhook posted to a merchant connector's own URL. */
    @Transactional(readOnly = true)
    public Optional<ResolvedConnector> webhookConnector(GatewayCode code, UUID connectorId) {
        return repository.findById(connectorId)
                .filter(row -> catalog.codeOf(row.getProviderId()) == code)
                .map(this::resolve);
    }

    /** Verification context for the platform account's webhook URL. */
    public Optional<GatewayContext> platformContext(GatewayCode code) {
        Map<String, String> credentials = platform.credentials(code);
        if (credentials.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new GatewayContext(null, null, code, platformMode(code, credentials), credentials,
                CredentialSource.PLATFORM));
    }

    public String webhookUrl(GatewayCode code, UUID connectorId) {
        return properties.getPublicApiUrl() + "/api/v1/webhooks/" + code.code() + "/" + connectorId;
    }

    // ------------------------------------------------------------------------------------------------------------

    ResolvedConnector resolve(MerchantConnector row) {
        GatewayCode code = catalog.codeOf(row.getProviderId());
        PaymentGateway adapter = registry.get(code);
        GatewayDescriptor descriptor = adapter.descriptor();
        Provider provider = catalog.provider(code);
        Map<String, String> credentials = Map.of();
        CredentialSource source = CredentialSource.NONE;
        ConnectorMode mode = row.getMode();
        String reason = null;

        if (row.hasOwnCredentials()) {
            source = CredentialSource.MERCHANT;
            try {
                credentials = decrypt(row);
            } catch (SecretCipher.SecretDecryptionException e) {
                reason = "Stored credentials cannot be decrypted (the encryption key changed). Enter them again.";
            }
        } else {
            Map<String, String> platformCredentials = platform.credentials(code);
            if (!platformCredentials.isEmpty() && missingRequired(descriptor, platformCredentials).isEmpty()) {
                source = CredentialSource.PLATFORM;
                credentials = platformCredentials;
                mode = platformMode(code, platformCredentials);
            } else {
                reason = "Not connected. Add your " + descriptor.displayName() + " credentials.";
            }
        }
        if (reason == null && !provider.isEnabled()) {
            reason = descriptor.displayName() + " is disabled on this FluxPay deployment.";
        }
        if (reason == null) {
            List<String> missing = missingRequired(descriptor, credentials);
            if (!missing.isEmpty()) {
                reason = "Missing credentials: " + String.join(", ", missing);
            }
        }
        if (reason == null && !modeAllowed(mode)) {
            reason = "Live credentials are disabled on this sandbox deployment.";
        }
        return new ResolvedConnector(row.getMerchantId(), code, row.getProviderId(), row.getId(), row.isEnabled(),
                row.getPriority(), row.getWeight(), mode, source, credentials, reason);
    }

    private ConnectorResponse toResponse(ResolvedConnector resolved, MerchantConnector row) {
        PaymentGateway adapter = registry.get(resolved.code());
        GatewayDescriptor descriptor = adapter.descriptor();
        Map<String, String> stored = resolved.source() == CredentialSource.MERCHANT ? resolved.credentials() : Map.of();
        List<ConnectorResponse.FieldView> fields = descriptor.credentialFields().stream()
                .map(f -> new ConnectorResponse.FieldView(f.key(), f.label(), f.secret(), f.required(), f.placeholder(),
                        f.help(), stored.containsKey(f.key()), f.secret() ? null : stored.get(f.key())))
                .toList();
        String hint = resolved.source() == CredentialSource.MERCHANT ? row.getCredentialsHint()
                : resolved.source() == CredentialSource.PLATFORM ? "Platform account" : null;
        boolean webhookSigning = descriptor.webhookCredential() != null
                && resolved.credentials().get(descriptor.webhookCredential()) != null;
        GatewayCircuitBreakers.State circuit = breakers.state(resolved.code());
        return new ConnectorResponse(row.getId(), resolved.code().code(), descriptor.displayName(), descriptor.integration(),
                descriptor.nextActionType().name(), resolved.enabled(), resolved.priority(), resolved.weight(),
                resolved.mode().name(), resolved.source().name(), resolved.configured(), resolved.usable(),
                resolved.unavailableReason(), hint, fields, descriptor.modeFromCredentials(), descriptor.currencies(),
                descriptor.methods(), descriptor.requiredCustomerFields(), webhookUrl(resolved.code(), row.getId()),
                webhookSigning, descriptor.webhookEvents(), descriptor.docsUrl(),
                new ConnectorResponse.CircuitView(circuit.state(), circuit.failureRate() < 0 ? null : circuit.failureRate(),
                        circuit.recentCalls()),
                row.getUpdatedAt());
    }

    private MerchantConnector row(UUID merchantId, GatewayCode code) {
        UUID providerId = catalog.provider(code).getId();
        return repository.findByMerchantIdAndProviderId(merchantId, providerId).orElseGet(() ->
                ensureConnectors(merchantId).stream().filter(r -> r.getProviderId().equals(providerId)).findFirst()
                        .orElseThrow(() -> PayflowException.notFound("Connector " + code.code())));
    }

    private Map<String, String> decrypt(MerchantConnector row) {
        GatewayCode code = catalog.codeOf(row.getProviderId());
        String json = cipher.decrypt(row.getCredentialsCiphertext(), cipherContext(row.getMerchantId(), code));
        return Json.read(json, new TypeReference<LinkedHashMap<String, String>>() {
        });
    }

    private ConnectorMode platformMode(GatewayCode code, Map<String, String> credentials) {
        PaymentGateway adapter = registry.get(code);
        return adapter.descriptor().modeFromCredentials()
                ? adapter.inferMode(credentials, ConnectorMode.TEST)
                : platform.configuredMode(code);
    }

    private boolean modeAllowed(ConnectorMode mode) {
        return mode != ConnectorMode.LIVE || properties.isProduction();
    }

    private static List<String> missingRequired(GatewayDescriptor descriptor, Map<String, String> credentials) {
        return descriptor.credentialFields().stream()
                .filter(CredentialField::required)
                .filter(f -> credentials.get(f.key()) == null || credentials.get(f.key()).isBlank())
                .map(CredentialField::key)
                .toList();
    }

    private static String cipherContext(UUID merchantId, GatewayCode code) {
        return "connector:" + merchantId + ":" + code.code();
    }

    private static GatewayCode parse(String code) {
        return GatewayCode.find(code).orElseThrow(() -> PayflowException.notFound("Gateway " + code));
    }
}
