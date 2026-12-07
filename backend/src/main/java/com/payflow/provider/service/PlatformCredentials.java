package com.payflow.provider.service;

import com.payflow.common.config.PayflowProperties;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Gateway credentials of the platform operator, read from environment variables. Merchants without their own
 * credentials for a gateway use these when payflow.connectors.platform-credentials-enabled is true.
 */
@Component
public class PlatformCredentials {

    private final PayflowProperties properties;

    public PlatformCredentials(PayflowProperties properties) {
        this.properties = properties;
    }

    public boolean enabled() {
        return properties.getConnectors().isPlatformCredentialsEnabled();
    }

    /** Non-placeholder platform values for the gateway; empty when the platform has none. */
    public Map<String, String> credentials(GatewayCode code) {
        if (!enabled()) {
            return Map.of();
        }
        PayflowProperties.Providers p = properties.getProviders();
        Map<String, String> raw = new LinkedHashMap<>();
        switch (code) {
            case STRIPE -> {
                raw.put("secretKey", p.getStripe().getSecretKey());
                raw.put("webhookSecret", p.getStripe().getWebhookSecret());
            }
            case RAZORPAY -> {
                raw.put("keyId", p.getRazorpay().getKeyId());
                raw.put("keySecret", p.getRazorpay().getKeySecret());
                raw.put("webhookSecret", p.getRazorpay().getWebhookSecret());
            }
            case CASHFREE -> {
                raw.put("appId", p.getCashfree().getAppId());
                raw.put("secretKey", p.getCashfree().getSecretKey());
            }
            case PAYU -> {
                raw.put("merchantKey", p.getPayu().getMerchantKey());
                raw.put("salt", p.getPayu().getSalt());
            }
            case ADYEN -> {
                raw.put("apiKey", p.getAdyen().getApiKey());
                raw.put("merchantAccount", p.getAdyen().getMerchantAccount());
                raw.put("hmacKey", p.getAdyen().getHmacKey());
                raw.put("liveUrlPrefix", p.getAdyen().getLiveUrlPrefix());
            }
        }
        Map<String, String> usable = new LinkedHashMap<>();
        raw.forEach((key, value) -> {
            if (!CredentialValues.isPlaceholder(value)) {
                usable.put(key, value.strip());
            }
        });
        return usable;
    }

    /** Configured mode for gateways whose keys do not encode it. */
    public ConnectorMode configuredMode(GatewayCode code) {
        PayflowProperties.Providers p = properties.getProviders();
        String mode = switch (code) {
            case CASHFREE -> p.getCashfree().getMode();
            case PAYU -> p.getPayu().getMode();
            case ADYEN -> p.getAdyen().getMode();
            default -> "TEST";
        };
        return mode != null && mode.strip().toUpperCase(Locale.ROOT).matches("LIVE|PROD|PRODUCTION")
                ? ConnectorMode.LIVE : ConnectorMode.TEST;
    }
}
