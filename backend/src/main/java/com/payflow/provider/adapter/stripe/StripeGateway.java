package com.payflow.provider.adapter.stripe;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.http.GatewayHttpClient;
import com.payflow.provider.http.HttpResult;
import com.payflow.provider.service.CredentialValues;
import com.payflow.provider.spi.AttemptRef;
import com.payflow.provider.spi.CreatePaymentCommand;
import com.payflow.provider.spi.CreateResult;
import com.payflow.provider.spi.CredentialField;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.GatewayDescriptor;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;
import com.payflow.provider.spi.GatewayPaymentStatus;
import com.payflow.provider.spi.GatewayRefundStatus;
import com.payflow.provider.spi.NextAction;
import com.payflow.provider.spi.NextActionType;
import com.payflow.provider.spi.PaymentGateway;
import com.payflow.provider.spi.RefundCommand;
import com.payflow.provider.spi.RefundResult;
import com.payflow.provider.spi.StatusResult;
import com.payflow.provider.spi.VerificationResult;
import com.payflow.provider.spi.WebhookEventData;
import com.payflow.provider.spi.WebhookRequest;
import com.payflow.provider.spi.WebhookSignatureException;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.payflow.provider.adapter.AdapterSupport.*;

/**
 * Stripe Checkout Sessions over the REST API: the customer is redirected to Stripe's hosted page. Webhooks are
 * verified with the endpoint signing secret ({@code Stripe-Signature}, HMAC-SHA256, 5 minute tolerance).
 */
@Component
public class StripeGateway implements PaymentGateway {

    static final String API_VERSION = "2024-06-20";
    private static final long SIGNATURE_TOLERANCE_SECONDS = 300;

    private static final GatewayDescriptor DESCRIPTOR = new GatewayDescriptor(
            GatewayCode.STRIPE, "Stripe", "Checkout Sessions", NextActionType.REDIRECT,
            List.of(new CredentialField("secretKey", "Secret key", true, true, "sk_test_...",
                            "Developers → API keys. A restricted key needs write access to Checkout Sessions and Refunds."),
                    new CredentialField("webhookSecret", "Webhook signing secret", true, false, "whsec_...",
                            "Add an endpoint for the webhook URL below in Developers → Webhooks and paste its signing secret.")),
            Set.of("USD", "EUR", "GBP", "INR", "SGD", "AUD", "CAD", "NZD", "JPY", "CHF", "SEK", "NOK", "DKK", "HKD",
                    "AED", "MXN", "BRL", "PLN", "CZK", "HUF", "RON", "MYR", "THB", "ZAR", "ILS", "SAR", "TRY", "IDR", "PHP"),
            Set.of("CARD", "WALLET", "BANK_TRANSFER", "PAYLATER"),
            Set.of(),
            true,
            "webhookSecret",
            List.of("checkout.session.completed", "checkout.session.async_payment_succeeded",
                    "checkout.session.async_payment_failed", "checkout.session.expired", "refund.created",
                    "refund.updated", "refund.failed"),
            "https://docs.stripe.com/payments/checkout");

    private final GatewayHttpClient http;
    private final PayflowProperties properties;
    private final Clock clock;

    public StripeGateway(GatewayHttpClient http, PayflowProperties properties, Clock clock) {
        this.http = http;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public GatewayDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public CreateResult createPayment(GatewayContext ctx, CreatePaymentCommand cmd) {
        Instant now = clock.instant();
        // Stripe accepts session expiry between 30 minutes and 24 hours from now.
        Instant expiresAt = clamp(cmd.expiresAt(), now.plus(Duration.ofMinutes(31)), now.plus(Duration.ofHours(23)));
        Map<String, String> form = new LinkedHashMap<>();
        form.put("mode", "payment");
        form.put("client_reference_id", cmd.paymentId().toString());
        form.put("success_url", cmd.returnUrl());
        form.put("cancel_url", cmd.cancelUrl());
        form.put("expires_at", String.valueOf(expiresAt.getEpochSecond()));
        form.put("line_items[0][quantity]", "1");
        form.put("line_items[0][price_data][currency]", cmd.currency().toLowerCase(Locale.ROOT));
        form.put("line_items[0][price_data][unit_amount]", String.valueOf(cmd.amountMinor()));
        form.put("line_items[0][price_data][product_data][name]", productName(cmd));
        if (cmd.customer() != null && cmd.customer().email() != null) {
            form.put("customer_email", cmd.customer().email());
        }
        if ("CARD".equals(cmd.paymentMethod())) {
            form.put("payment_method_types[0]", "card");
        }
        putMetadata(form, "metadata", cmd);
        putMetadata(form, "payment_intent_data[metadata]", cmd);
        if (cmd.description() != null) {
            form.put("payment_intent_data[description]", clean(cmd.description(), 500));
        }
        JsonNode session = post(ctx, "create_payment", "/v1/checkout/sessions", form, "fp-" + cmd.attemptId())
                .requireJson();
        String id = text(session, "id");
        String url = text(session, "url");
        if (id == null || url == null) {
            throw new GatewayException(GatewayCode.STRIPE, GatewayErrorKind.UNEXPECTED_RESPONSE,
                    "Stripe did not return a Checkout Session URL");
        }
        return new CreateResult(id, NextAction.redirect(url), text(session, "status"));
    }

    @Override
    public StatusResult fetchStatus(GatewayContext ctx, AttemptRef attempt) {
        JsonNode session = get(ctx, "fetch_status", "/v1/checkout/sessions/" + urlSafe(attempt.providerReference())
                + "?expand%5B%5D=payment_intent&expand%5B%5D=payment_intent.payment_method").requireJson();
        return sessionStatus(session);
    }

    @Override
    public void cancel(GatewayContext ctx, AttemptRef attempt) {
        HttpResult result = post(ctx, "cancel", "/v1/checkout/sessions/" + urlSafe(attempt.providerReference()) + "/expire",
                Map.of(), null);
        // 400 means the session is already complete or expired; nothing left to cancel.
        if (!result.ok() && result.status() != 400) {
            result.requireSuccess();
        }
    }

    @Override
    public RefundResult refund(GatewayContext ctx, RefundCommand cmd) {
        String paymentIntent = cmd.providerTransactionId();
        if (paymentIntent == null) {
            paymentIntent = fetchStatus(ctx, new AttemptRef(cmd.paymentId(), cmd.attemptId(), cmd.providerReference(),
                    null, cmd.amountMinor(), cmd.currency())).providerTransactionId();
        }
        if (paymentIntent == null) {
            throw new GatewayException(GatewayCode.STRIPE, GatewayErrorKind.INVALID_REQUEST,
                    "Stripe has no captured PaymentIntent for this payment");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("payment_intent", paymentIntent);
        form.put("amount", String.valueOf(cmd.amountMinor()));
        form.put("metadata[fluxpay_refund_id]", cmd.refundId().toString());
        form.put("metadata[fluxpay_payment_id]", cmd.paymentId().toString());
        if (cmd.reason() != null) {
            String reason = cmd.reason().toLowerCase(Locale.ROOT).replace(' ', '_');
            if (Set.of("duplicate", "fraudulent", "requested_by_customer").contains(reason)) {
                form.put("reason", reason);
            } else {
                form.put("metadata[reason]", clean(cmd.reason(), 450));
            }
        }
        JsonNode refund = post(ctx, "refund", "/v1/refunds", form, "fp-refund-" + cmd.refundId()).requireJson();
        return refundResult(refund);
    }

    @Override
    public Optional<RefundResult> fetchRefund(GatewayContext ctx, RefundCommand cmd) {
        if (cmd.providerRefundReference() != null) {
            return Optional.of(refundResult(get(ctx, "fetch_refund", "/v1/refunds/" + urlSafe(cmd.providerRefundReference()))
                    .requireJson()));
        }
        if (cmd.providerTransactionId() == null) {
            return Optional.empty();
        }
        JsonNode list = get(ctx, "fetch_refund", "/v1/refunds?limit=100&payment_intent=" + urlSafe(cmd.providerTransactionId()))
                .requireJson();
        for (JsonNode refund : list.path("data")) {
            if (cmd.refundId().toString().equals(textAt(refund, "metadata.fluxpay_refund_id"))) {
                return Optional.of(refundResult(refund));
            }
        }
        return Optional.empty();
    }

    @Override
    public List<WebhookEventData> parseWebhook(GatewayContext ctx, WebhookRequest request) {
        String secret = ctx.get("webhookSecret");
        if (secret == null) {
            throw new WebhookSignatureException("No Stripe webhook signing secret is configured for this connector");
        }
        verifySignature(request.header("Stripe-Signature"), request.body(), secret);
        JsonNode event = Json.tree(request.body());
        String eventId = text(event, "id");
        String type = text(event, "type");
        JsonNode object = path(event, "data.object");
        if (eventId == null || type == null || object == null) {
            throw new WebhookSignatureException("Malformed Stripe event");
        }
        WebhookEventData data = switch (type) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded",
                 "checkout.session.async_payment_failed", "checkout.session.expired" -> {
                StatusResult status = switch (type) {
                    case "checkout.session.async_payment_succeeded" -> sessionStatus(object, GatewayPaymentStatus.SUCCEEDED);
                    case "checkout.session.async_payment_failed" -> sessionStatus(object, GatewayPaymentStatus.FAILED)
                            .withFailure("async_payment_failed", "The bank declined or the customer did not complete the payment");
                    case "checkout.session.expired" -> sessionStatus(object, GatewayPaymentStatus.EXPIRED);
                    default -> sessionStatus(object);
                };
                yield WebhookEventData.payment(eventId, type, uuidOrNull(textAt(object, "metadata.fluxpay_attempt_id")),
                        text(object, "id"), status);
            }
            case "refund.created", "refund.updated", "refund.failed", "charge.refund.updated" ->
                    WebhookEventData.refund(eventId, type, uuidOrNull(textAt(object, "metadata.fluxpay_refund_id")),
                            text(object, "id"), refundResult(object));
            default -> WebhookEventData.ignored(eventId, type);
        };
        return List.of(data);
    }

    @Override
    public VerificationResult verifyCredentials(GatewayContext ctx) {
        HttpResult result = get(ctx, "verify", "/v1/checkout/sessions?limit=1");
        if (result.ok()) {
            return VerificationResult.ok("Connected to Stripe in " + (ctx.live() ? "live" : "test") + " mode.");
        }
        if (result.status() == 401) {
            return VerificationResult.failed("Stripe rejected the secret key.");
        }
        if (result.status() == 403) {
            return VerificationResult.failed("The key is valid but lacks access to Checkout Sessions.");
        }
        return VerificationResult.failed("Stripe returned HTTP " + result.status() + ".");
    }

    @Override
    public ConnectorMode inferMode(Map<String, String> credentials, ConnectorMode requested) {
        String key = credentials.getOrDefault("secretKey", "");
        return key.startsWith("sk_live_") || key.startsWith("rk_live_") ? ConnectorMode.LIVE : ConnectorMode.TEST;
    }

    @Override
    public String credentialHint(Map<String, String> credentials) {
        return CredentialValues.mask(credentials.get("secretKey"));
    }

    // ------------------------------------------------------------------------------------------------------------

    private StatusResult sessionStatus(JsonNode session) {
        String status = text(session, "status");
        String paymentStatus = text(session, "payment_status");
        GatewayPaymentStatus normalized;
        if ("complete".equals(status) && ("paid".equals(paymentStatus) || "no_payment_required".equals(paymentStatus))) {
            normalized = GatewayPaymentStatus.SUCCEEDED;
        } else if ("complete".equals(status)) {
            normalized = GatewayPaymentStatus.PROCESSING;
        } else if ("expired".equals(status)) {
            normalized = GatewayPaymentStatus.EXPIRED;
        } else {
            normalized = GatewayPaymentStatus.PENDING;
        }
        return sessionStatus(session, normalized);
    }

    private StatusResult sessionStatus(JsonNode session, GatewayPaymentStatus normalized) {
        JsonNode intent = session.get("payment_intent");
        String intentId = intent == null || intent.isNull() ? null : intent.isObject() ? text(intent, "id") : intent.asText();
        String method = intent != null && intent.isObject() ? textAt(intent, "payment_method.type") : null;
        StatusResult result = StatusResult.of(normalized, text(session, "status") + "/" + text(session, "payment_status"))
                .withTransaction(intentId, longOrNull(session, "amount_total"), upper(text(session, "currency")),
                        methodFamily(method));
        JsonNode error = intent != null && intent.isObject() ? intent.get("last_payment_error") : null;
        if (error != null && !error.isNull() && normalized != GatewayPaymentStatus.SUCCEEDED) {
            String code = text(error, "decline_code") != null ? text(error, "decline_code") : text(error, "code");
            result = result.withFailure(code, text(error, "message"));
        }
        return result;
    }

    private static RefundResult refundResult(JsonNode refund) {
        String status = text(refund, "status");
        GatewayRefundStatus normalized = switch (status == null ? "" : status) {
            case "succeeded" -> GatewayRefundStatus.SUCCEEDED;
            case "failed", "canceled" -> GatewayRefundStatus.FAILED;
            default -> GatewayRefundStatus.PENDING;
        };
        String failure = text(refund, "failure_reason");
        return new RefundResult(normalized, text(refund, "id"), normalized == GatewayRefundStatus.FAILED ? failure : null,
                normalized == GatewayRefundStatus.FAILED && failure != null ? "Stripe refund failed: " + failure : null, status);
    }

    void verifySignature(String header, String body, String secret) {
        if (header == null || header.isBlank()) {
            throw new WebhookSignatureException("Missing Stripe-Signature header");
        }
        String timestamp = null;
        List<String> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] kv = part.strip().split("=", 2);
            if (kv.length != 2) continue;
            if (kv[0].equals("t")) timestamp = kv[1];
            if (kv[0].equals("v1")) signatures.add(kv[1]);
        }
        if (timestamp == null || signatures.isEmpty()) {
            throw new WebhookSignatureException("Malformed Stripe-Signature header");
        }
        long age;
        try {
            age = Math.abs(clock.instant().getEpochSecond() - Long.parseLong(timestamp));
        } catch (NumberFormatException e) {
            throw new WebhookSignatureException("Malformed Stripe-Signature timestamp");
        }
        if (age > SIGNATURE_TOLERANCE_SECONDS) {
            throw new WebhookSignatureException("Stripe signature timestamp is outside the tolerance window");
        }
        String expected = Hashing.hmacSha256Hex(secret, timestamp + "." + body);
        if (signatures.stream().noneMatch(sig -> Hashing.constantTimeEquals(expected, sig))) {
            throw new WebhookSignatureException("Stripe signature mismatch");
        }
    }

    private void putMetadata(Map<String, String> form, String prefix, CreatePaymentCommand cmd) {
        form.put(prefix + "[fluxpay_payment_id]", cmd.paymentId().toString());
        form.put(prefix + "[fluxpay_attempt_id]", cmd.attemptId().toString());
        form.put(prefix + "[order_id]", clean(cmd.orderId(), 450));
    }

    private static String productName(CreatePaymentCommand cmd) {
        String name = cmd.description() != null ? cmd.description() : "Order " + cmd.orderId();
        return clean(name, 250);
    }

    private HttpResult post(GatewayContext ctx, String operation, String path, Map<String, String> form, String idempotencyKey) {
        HttpRequest.Builder builder = request(ctx, path)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(GatewayHttpClient.form(form)));
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(GatewayCode.STRIPE, operation, builder);
    }

    private HttpResult get(GatewayContext ctx, String operation, String path) {
        return http.send(GatewayCode.STRIPE, operation, request(ctx, path).GET());
    }

    private HttpRequest.Builder request(GatewayContext ctx, String path) {
        return HttpRequest.newBuilder(URI.create(properties.getProviders().getStripe().getBaseUrl() + path))
                .header("Authorization", "Bearer " + ctx.require("secretKey"))
                .header("Stripe-Version", API_VERSION)
                .header("Accept", "application/json");
    }

    private static String urlSafe(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_\\-]+")) {
            throw new GatewayException(GatewayCode.STRIPE, GatewayErrorKind.INVALID_REQUEST, "Invalid Stripe reference");
        }
        return value;
    }
}
