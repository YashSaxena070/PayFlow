package com.payflow.provider.spi;

import com.payflow.provider.domain.GatewayCode;

import java.util.List;
import java.util.Set;

/**
 * Static facts about a gateway integration.
 *
 * @param currencies             ISO currencies the integration accepts
 * @param methods                payment method families the gateway's checkout offers
 * @param requiredCustomerFields customer fields the gateway requires (name, email, phone)
 * @param modeFromCredentials    true when TEST/LIVE is implied by the key itself (Stripe, Razorpay)
 */
public record GatewayDescriptor(
        GatewayCode code,
        String displayName,
        String integration,
        NextActionType nextActionType,
        List<CredentialField> credentialFields,
        Set<String> currencies,
        Set<String> methods,
        Set<String> requiredCustomerFields,
        boolean modeFromCredentials,
        String webhookCredential,
        List<String> webhookEvents,
        String docsUrl
) {
}
