package com.payflow.provider.spi;

import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A gateway integration. Implementations are stateless; credentials and mode arrive in the {@link GatewayContext}.
 * Every method talks to the real gateway API; there are no simulated paths.
 */
public interface PaymentGateway {

    GatewayDescriptor descriptor();

    default GatewayCode code() {
        return descriptor().code();
    }

    /** Creates the payment at the gateway. Never moves money: the customer still has to complete the next action. */
    CreateResult createPayment(GatewayContext context, CreatePaymentCommand command);

    StatusResult fetchStatus(GatewayContext context, AttemptRef attempt);

    /** Captures an AUTHORIZED payment. Only gateways that can return AUTHORIZED implement this. */
    default StatusResult capture(GatewayContext context, AttemptRef attempt) {
        throw new GatewayException(code(), GatewayErrorKind.UNSUPPORTED, code().code() + " does not support manual capture");
    }

    /** Best effort: stops the customer from completing an attempt that FluxPay has abandoned. */
    default void cancel(GatewayContext context, AttemptRef attempt) {
    }

    RefundResult refund(GatewayContext context, RefundCommand command);

    /** Looks up a refund's current state; empty when the gateway offers no lookup for it. */
    Optional<RefundResult> fetchRefund(GatewayContext context, RefundCommand command);

    /** Verifies the notification's signature and normalizes it. Throws {@link WebhookSignatureException}. */
    List<WebhookEventData> parseWebhook(GatewayContext context, WebhookRequest request);

    /** Status carried by a signed customer return (PayU posts the result to the return URL). */
    default Optional<StatusResult> parseReturn(GatewayContext context, AttemptRef attempt, Map<String, String> params) {
        return Optional.empty();
    }

    /** Makes a harmless authenticated call to confirm the credentials work. */
    VerificationResult verifyCredentials(GatewayContext context);

    /** Body to acknowledge a webhook with. */
    default String webhookAck() {
        return "{\"received\":true}";
    }

    /** TEST or LIVE, inferred from credentials where the gateway encodes it in the key. */
    default ConnectorMode inferMode(Map<String, String> credentials, ConnectorMode requested) {
        return requested == null ? ConnectorMode.TEST : requested;
    }

    /** A non-secret hint that identifies the credentials, e.g. {@code rzp_test_...a1B2}. */
    String credentialHint(Map<String, String> credentials);
}
