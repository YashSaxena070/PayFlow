package com.payflow.provider.adapter.razorpay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.http.GatewayHttpClient;
import com.payflow.provider.http.HttpResult;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.payflow.provider.adapter.AdapterSupport.*;

/**
 * Razorpay Orders API + Standard Checkout. FluxPay creates the order server side; the hosted checkout opens
 * Razorpay's checkout.js with the order id and posts the result back to FluxPay's return URL. Authorized
 * payments are captured by FluxPay, so the dashboard's auto-capture setting does not matter.
 */
@Component
public class RazorpayGateway implements PaymentGateway {

    private static final GatewayDescriptor DESCRIPTOR = new GatewayDescriptor(
            GatewayCode.RAZORPAY, "Razorpay", "Orders + Standard Checkout", NextActionType.SDK,
            List.of(new CredentialField("keyId", "Key ID", false, true, "rzp_test_...",
                            "Account & Settings → API keys."),
                    new CredentialField("keySecret", "Key secret", true, true, "",
                            "Shown once when the key is generated."),
                    new CredentialField("webhookSecret", "Webhook secret", true, false, "",
                            "The secret you set when adding the webhook URL below under Account & Settings → Webhooks.")),
            Set.of("INR", "USD", "EUR", "GBP", "SGD", "AED", "AUD", "CAD"),
            Set.of("CARD", "UPI", "NETBANKING", "WALLET", "PAYLATER"),
            Set.of(),
            true,
            "webhookSecret",
            List.of("payment.authorized", "payment.captured", "payment.failed", "order.paid", "refund.processed",
                    "refund.failed"),
            "https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/");

    private final GatewayHttpClient http;
    private final PayflowProperties properties;

    public RazorpayGateway(GatewayHttpClient http, PayflowProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    @Override
    public GatewayDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public CreateResult createPayment(GatewayContext ctx, CreatePaymentCommand cmd) {
        ObjectNode body = Json.object();
        body.put("amount", cmd.amountMinor());
        body.put("currency", cmd.currency());
        body.put("receipt", compact(cmd.attemptId()));
        ObjectNode notes = body.putObject("notes");
        notes.put("fluxpay_payment_id", cmd.paymentId().toString());
        notes.put("fluxpay_attempt_id", cmd.attemptId().toString());
        notes.put("order_id", clean(cmd.orderId(), 250));
        JsonNode order = send(ctx, "create_payment", "POST", "/v1/orders", body).requireJson();
        String orderId = text(order, "id");
        if (orderId == null) {
            throw new GatewayException(GatewayCode.RAZORPAY, GatewayErrorKind.UNEXPECTED_RESPONSE, "Razorpay did not return an order id");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("key", ctx.require("keyId"));
        params.put("order_id", orderId);
        params.put("amount", cmd.amountMinor());
        params.put("currency", cmd.currency());
        params.put("name", clean(cmd.merchantName(), 80));
        if (cmd.description() != null) {
            params.put("description", clean(cmd.description(), 250));
        }
        Map<String, String> prefill = new LinkedHashMap<>();
        if (cmd.customer() != null) {
            if (cmd.customer().name() != null) prefill.put("name", cmd.customer().name());
            if (cmd.customer().email() != null) prefill.put("email", cmd.customer().email());
            if (cmd.customer().phone() != null) prefill.put("contact", cmd.customer().phone());
        }
        if (cmd.paymentMethod() != null) {
            String method = switch (cmd.paymentMethod()) {
                case "UPI" -> "upi";
                case "CARD" -> "card";
                case "NETBANKING" -> "netbanking";
                case "WALLET" -> "wallet";
                case "PAYLATER" -> "paylater";
                default -> null;
            };
            if (method != null) prefill.put("method", method);
        }
        if (!prefill.isEmpty()) {
            params.put("prefill", prefill);
        }
        params.put("notes", Map.of("fluxpay_payment_id", cmd.paymentId().toString(),
                "fluxpay_attempt_id", cmd.attemptId().toString()));
        params.put("callback_url", cmd.returnUrl());
        params.put("redirect", true);
        return new CreateResult(orderId, NextAction.sdk("razorpay", params), text(order, "status"));
    }

    @Override
    public StatusResult fetchStatus(GatewayContext ctx, AttemptRef attempt) {
        String orderId = safe(attempt.providerReference());
        JsonNode order = send(ctx, "fetch_status", "GET", "/v1/orders/" + orderId, null).requireJson();
        JsonNode payments = send(ctx, "fetch_status", "GET", "/v1/orders/" + orderId + "/payments", null).requireJson();
        JsonNode captured = null;
        JsonNode authorized = null;
        JsonNode latestFailed = null;
        for (JsonNode payment : payments.path("items")) {
            String status = text(payment, "status");
            if ("captured".equals(status) || "refunded".equals(status)) {
                captured = payment;
            } else if ("authorized".equals(status)) {
                authorized = payment;
            } else if ("failed".equals(status)
                    && (latestFailed == null || payment.path("created_at").asLong() > latestFailed.path("created_at").asLong())) {
                latestFailed = payment;
            }
        }
        String orderStatus = text(order, "status");
        if (captured != null) {
            return paymentStatus(GatewayPaymentStatus.SUCCEEDED, captured, orderStatus);
        }
        if (authorized != null) {
            return paymentStatus(GatewayPaymentStatus.AUTHORIZED, authorized, orderStatus);
        }
        if ("paid".equals(orderStatus)) {
            return StatusResult.of(GatewayPaymentStatus.SUCCEEDED, orderStatus)
                    .withTransaction(null, longOrNull(order, "amount_paid"), upper(text(order, "currency")), null);
        }
        StatusResult pending = StatusResult.of(GatewayPaymentStatus.PENDING, orderStatus);
        if (latestFailed != null) {
            pending = pending.withFailure(failureCode(latestFailed), text(latestFailed, "error_description"));
        }
        return pending;
    }

    @Override
    public StatusResult capture(GatewayContext ctx, AttemptRef attempt) {
        String paymentId = safe(attempt.providerTransactionId());
        ObjectNode body = Json.object();
        body.put("amount", attempt.amountMinor());
        body.put("currency", attempt.currency());
        HttpResult result = send(ctx, "capture", "POST", "/v1/payments/" + paymentId + "/capture", body);
        if (!result.ok()) {
            // Already captured (for example by dashboard auto-capture): report the current state instead.
            return fetchStatus(ctx, attempt);
        }
        return paymentStatus(GatewayPaymentStatus.SUCCEEDED, result.requireJson(), "captured");
    }

    @Override
    public RefundResult refund(GatewayContext ctx, RefundCommand cmd) {
        String paymentId = cmd.providerTransactionId();
        if (paymentId == null) {
            paymentId = fetchStatus(ctx, new AttemptRef(cmd.paymentId(), cmd.attemptId(), cmd.providerReference(), null,
                    cmd.amountMinor(), cmd.currency())).providerTransactionId();
        }
        if (paymentId == null) {
            throw new GatewayException(GatewayCode.RAZORPAY, GatewayErrorKind.INVALID_REQUEST,
                    "Razorpay has no captured payment for this order");
        }
        ObjectNode body = Json.object();
        body.put("amount", cmd.amountMinor());
        body.put("speed", "normal");
        body.put("receipt", compact(cmd.refundId()));
        ObjectNode notes = body.putObject("notes");
        notes.put("fluxpay_refund_id", cmd.refundId().toString());
        if (cmd.reason() != null) {
            notes.put("reason", clean(cmd.reason(), 250));
        }
        return refundResult(send(ctx, "refund", "POST", "/v1/payments/" + safe(paymentId) + "/refund", body).requireJson());
    }

    @Override
    public Optional<RefundResult> fetchRefund(GatewayContext ctx, RefundCommand cmd) {
        if (cmd.providerRefundReference() != null) {
            return Optional.of(refundResult(send(ctx, "fetch_refund", "GET", "/v1/refunds/"
                    + safe(cmd.providerRefundReference()), null).requireJson()));
        }
        if (cmd.providerTransactionId() == null) {
            return Optional.empty();
        }
        JsonNode list = send(ctx, "fetch_refund", "GET", "/v1/payments/" + safe(cmd.providerTransactionId())
                + "/refunds?count=100", null).requireJson();
        for (JsonNode refund : list.path("items")) {
            if (cmd.refundId().toString().equals(textAt(refund, "notes.fluxpay_refund_id"))
                    || compact(cmd.refundId()).equals(text(refund, "receipt"))) {
                return Optional.of(refundResult(refund));
            }
        }
        return Optional.empty();
    }

    @Override
    public List<WebhookEventData> parseWebhook(GatewayContext ctx, WebhookRequest request) {
        String secret = ctx.get("webhookSecret");
        if (secret == null) {
            throw new WebhookSignatureException("No Razorpay webhook secret is configured for this connector");
        }
        String signature = request.header("X-Razorpay-Signature");
        if (signature == null || !Hashing.constantTimeEquals(Hashing.hmacSha256Hex(secret, request.body()), signature)) {
            throw new WebhookSignatureException("Razorpay signature mismatch");
        }
        JsonNode event = Json.tree(request.body());
        String type = text(event, "event");
        String eventId = request.header("x-razorpay-event-id");
        if (eventId == null) {
            eventId = "rzp:" + Hashing.sha256Hex(request.body()).substring(0, 40);
        }
        JsonNode payment = path(event, "payload.payment.entity");
        JsonNode order = path(event, "payload.order.entity");
        JsonNode refund = path(event, "payload.refund.entity");
        if (type == null) {
            throw new WebhookSignatureException("Malformed Razorpay event");
        }
        WebhookEventData data = switch (type) {
            case "payment.captured" -> WebhookEventData.payment(eventId, type,
                    uuidOrNull(textAt(payment, "notes.fluxpay_attempt_id")), text(payment, "order_id"),
                    paymentStatus(GatewayPaymentStatus.SUCCEEDED, payment, "captured"));
            case "order.paid" -> WebhookEventData.payment(eventId, type,
                    uuidOrNull(textAt(order, "notes.fluxpay_attempt_id")), text(order, "id"),
                    payment != null ? paymentStatus(GatewayPaymentStatus.SUCCEEDED, payment, "paid")
                            : StatusResult.of(GatewayPaymentStatus.SUCCEEDED, "paid")
                            .withTransaction(null, longOrNull(order, "amount_paid"), upper(text(order, "currency")), null));
            case "payment.authorized" -> WebhookEventData.payment(eventId, type,
                    uuidOrNull(textAt(payment, "notes.fluxpay_attempt_id")), text(payment, "order_id"),
                    paymentStatus(GatewayPaymentStatus.AUTHORIZED, payment, "authorized"));
            case "payment.failed" -> WebhookEventData.payment(eventId, type,
                    uuidOrNull(textAt(payment, "notes.fluxpay_attempt_id")), text(payment, "order_id"),
                    StatusResult.of(GatewayPaymentStatus.PENDING, "failed")
                            .withFailure(failureCode(payment), text(payment, "error_description")));
            case "refund.processed", "refund.failed", "refund.created" -> WebhookEventData.refund(eventId, type,
                    uuidOrNull(textAt(refund, "notes.fluxpay_refund_id")), text(refund, "id"), refundResult(refund));
            default -> WebhookEventData.ignored(eventId, type);
        };
        return List.of(data);
    }

    /** The specific reason (bank_technical_error, insufficient_funds, ...) when Razorpay gives one. */
    private static String failureCode(JsonNode payment) {
        String reason = text(payment, "error_reason");
        return reason != null ? reason : text(payment, "error_code");
    }

    @Override
    public Optional<StatusResult> parseReturn(GatewayContext ctx, AttemptRef attempt, Map<String, String> params) {
        String paymentId = params.get("razorpay_payment_id");
        String orderId = params.get("razorpay_order_id");
        String signature = params.get("razorpay_signature");
        if (paymentId != null && orderId != null && signature != null && orderId.equals(attempt.providerReference())) {
            String expected = Hashing.hmacSha256Hex(ctx.require("keySecret"), orderId + "|" + paymentId);
            if (Hashing.constantTimeEquals(expected, signature)) {
                // Proves the customer completed checkout; capture is confirmed by the status API or webhook.
                return Optional.of(StatusResult.of(GatewayPaymentStatus.PROCESSING, "checkout_completed")
                        .withTransaction(paymentId, null, null, null));
            }
        }
        if (params.containsKey("error[code]")) {
            return Optional.of(StatusResult.of(GatewayPaymentStatus.PENDING, "checkout_failed")
                    .withFailure(params.get("error[reason]") != null ? params.get("error[reason]") : params.get("error[code]"),
                            params.get("error[description]")));
        }
        return Optional.empty();
    }

    @Override
    public VerificationResult verifyCredentials(GatewayContext ctx) {
        HttpResult result = send(ctx, "verify", "GET", "/v1/orders?count=1", null);
        if (result.ok()) {
            return VerificationResult.ok("Connected to Razorpay in " + (ctx.live() ? "live" : "test") + " mode.");
        }
        if (result.status() == 401) {
            return VerificationResult.failed("Razorpay rejected the key ID or key secret.");
        }
        return VerificationResult.failed("Razorpay returned HTTP " + result.status() + ".");
    }

    @Override
    public ConnectorMode inferMode(Map<String, String> credentials, ConnectorMode requested) {
        return credentials.getOrDefault("keyId", "").startsWith("rzp_live_") ? ConnectorMode.LIVE : ConnectorMode.TEST;
    }

    @Override
    public String credentialHint(Map<String, String> credentials) {
        return credentials.get("keyId");
    }

    // ------------------------------------------------------------------------------------------------------------

    private static StatusResult paymentStatus(GatewayPaymentStatus status, JsonNode payment, String raw) {
        return StatusResult.of(status, raw).withTransaction(text(payment, "id"), longOrNull(payment, "amount"),
                upper(text(payment, "currency")), methodFamily(text(payment, "method")));
    }

    private static RefundResult refundResult(JsonNode refund) {
        String status = text(refund, "status");
        GatewayRefundStatus normalized = switch (status == null ? "" : status) {
            case "processed" -> GatewayRefundStatus.SUCCEEDED;
            case "failed" -> GatewayRefundStatus.FAILED;
            default -> GatewayRefundStatus.PENDING;
        };
        return new RefundResult(normalized, text(refund, "id"),
                normalized == GatewayRefundStatus.FAILED ? "refund_failed" : null,
                normalized == GatewayRefundStatus.FAILED ? "Razorpay could not process the refund" : null, status);
    }

    private HttpResult send(GatewayContext ctx, String operation, String method, String path, JsonNode body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(properties.getProviders().getRazorpay().getBaseUrl() + path))
                .header("Authorization", GatewayHttpClient.basicAuth(ctx.require("keyId"), ctx.require("keySecret")))
                .header("Accept", "application/json");
        if (body != null) {
            builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(Json.write(body)));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(GatewayCode.RAZORPAY, operation, builder);
    }

    private static String safe(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_]+")) {
            throw new GatewayException(GatewayCode.RAZORPAY, GatewayErrorKind.INVALID_REQUEST, "Invalid Razorpay reference");
        }
        return value;
    }
}
