package com.payflow.provider.adapter.cashfree;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
import com.payflow.common.money.Money;
import com.payflow.common.web.Urls;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.http.GatewayHttpClient;
import com.payflow.provider.http.HttpResult;
import com.payflow.provider.service.CredentialValues;
import com.payflow.provider.spi.AttemptRef;
import com.payflow.provider.spi.CreatePaymentCommand;
import com.payflow.provider.spi.CreateResult;
import com.payflow.provider.spi.CredentialField;
import com.payflow.provider.spi.CustomerInfo;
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

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.payflow.provider.adapter.AdapterSupport.*;

/**
 * Cashfree Payment Gateway, API version 2023-08-01: FluxPay creates the order and the hosted checkout opens
 * Cashfree's JS SDK with the returned payment session id. Webhooks are signed with the client secret
 * (base64 HMAC-SHA256 of timestamp + raw body).
 */
@Component
public class CashfreeGateway implements PaymentGateway {

    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private static final GatewayDescriptor DESCRIPTOR = new GatewayDescriptor(
            GatewayCode.CASHFREE, "Cashfree", "Orders + Checkout JS", NextActionType.SDK,
            List.of(new CredentialField("appId", "App ID", false, true, "",
                            "Developers → API keys (use the Test environment keys for sandbox)."),
                    new CredentialField("secretKey", "Secret key", true, true, "",
                            "Also used to verify webhook signatures.")),
            Set.of("INR"),
            Set.of("CARD", "UPI", "NETBANKING", "WALLET", "PAYLATER"),
            Set.of("phone"),
            false,
            "secretKey",
            List.of("PAYMENT_SUCCESS_WEBHOOK", "PAYMENT_FAILED_WEBHOOK", "PAYMENT_USER_DROPPED_WEBHOOK",
                    "REFUND_STATUS_WEBHOOK"),
            "https://www.cashfree.com/docs/payments/online/web/redirect");

    private final GatewayHttpClient http;
    private final PayflowProperties properties;
    private final Clock clock;

    public CashfreeGateway(GatewayHttpClient http, PayflowProperties properties, Clock clock) {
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
        String orderId = "fp_" + compact(cmd.attemptId());
        Instant now = clock.instant();
        Instant expiry = clamp(cmd.expiresAt(), now.plus(Duration.ofMinutes(16)), now.plus(Duration.ofDays(29)));

        ObjectNode body = Json.object();
        body.put("order_id", orderId);
        body.put("order_amount", new BigDecimal(Money.toMajorString(cmd.amountMinor(), cmd.currency())));
        body.put("order_currency", cmd.currency());
        CustomerInfo customer = cmd.customer();
        ObjectNode details = body.putObject("customer_details");
        details.put("customer_id", customerId(customer, cmd.paymentId()));
        details.put("customer_phone", phone(customer == null ? null : customer.phone()));
        if (customer != null && customer.email() != null) details.put("customer_email", customer.email());
        if (customer != null && customer.name() != null) details.put("customer_name", clean(customer.name(), 100));
        ObjectNode meta = body.putObject("order_meta");
        // Cashfree appends nothing to return_url; FluxPay's return URL already identifies the attempt.
        meta.put("return_url", cmd.returnUrl());
        if (Urls.isHttps(cmd.webhookUrl())) {
            meta.put("notify_url", cmd.webhookUrl());
        }
        String methods = paymentMethods(cmd.paymentMethod());
        if (methods != null) {
            meta.put("payment_methods", methods);
        }
        body.put("order_expiry_time", EXPIRY_FORMAT.format(expiry.atOffset(ZoneOffset.UTC)));
        if (cmd.description() != null) {
            body.put("order_note", clean(cmd.description(), 200));
        }
        ObjectNode tags = body.putObject("order_tags");
        tags.put("fluxpay_payment_id", cmd.paymentId().toString());
        tags.put("fluxpay_attempt_id", cmd.attemptId().toString());

        JsonNode order = send(ctx, "create_payment", "POST", "/orders", body, "fp-" + cmd.attemptId()).requireJson();
        String sessionId = text(order, "payment_session_id");
        if (sessionId == null) {
            throw new GatewayException(GatewayCode.CASHFREE, GatewayErrorKind.UNEXPECTED_RESPONSE,
                    "Cashfree did not return a payment session id");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("paymentSessionId", sessionId);
        params.put("mode", ctx.live() ? "production" : "sandbox");
        params.put("redirectTarget", "_self");
        return new CreateResult(orderId, NextAction.sdk("cashfree", params), text(order, "order_status"));
    }

    @Override
    public StatusResult fetchStatus(GatewayContext ctx, AttemptRef attempt) {
        String orderId = safe(attempt.providerReference());
        JsonNode order = send(ctx, "fetch_status", "GET", "/orders/" + orderId, null, null).requireJson();
        String orderStatus = text(order, "order_status");
        if ("EXPIRED".equals(orderStatus)) {
            return StatusResult.of(GatewayPaymentStatus.EXPIRED, orderStatus);
        }
        if ("TERMINATED".equals(orderStatus) || "TERMINATION_REQUESTED".equals(orderStatus)) {
            return StatusResult.of(GatewayPaymentStatus.CANCELLED, orderStatus);
        }
        JsonNode payments = send(ctx, "fetch_status", "GET", "/orders/" + orderId + "/payments", null, null).requireJson();
        JsonNode success = null;
        JsonNode pending = null;
        JsonNode latest = null;
        for (JsonNode payment : payments) {
            String status = text(payment, "payment_status");
            if ("SUCCESS".equals(status)) success = payment;
            if ("PENDING".equals(status)) pending = payment;
            if (latest == null || String.valueOf(text(payment, "payment_time"))
                    .compareTo(String.valueOf(text(latest, "payment_time"))) > 0) {
                latest = payment;
            }
        }
        String currency = text(order, "order_currency");
        if (success != null || "PAID".equals(orderStatus)) {
            JsonNode payment = success != null ? success : latest;
            BigDecimal amount = payment != null && payment.has("payment_amount")
                    ? payment.get("payment_amount").decimalValue() : order.path("order_amount").decimalValue();
            return StatusResult.of(GatewayPaymentStatus.SUCCEEDED, orderStatus)
                    .withTransaction(payment == null ? null : text(payment, "cf_payment_id"),
                            Money.toMinor(amount, currency), currency,
                            payment == null ? null : methodFamily(text(payment, "payment_group")));
        }
        if (pending != null) {
            return StatusResult.of(GatewayPaymentStatus.PROCESSING, "PENDING")
                    .withTransaction(text(pending, "cf_payment_id"), null, currency, methodFamily(text(pending, "payment_group")));
        }
        StatusResult result = StatusResult.of(GatewayPaymentStatus.PENDING, orderStatus);
        if (latest != null && ("FAILED".equals(text(latest, "payment_status"))
                || "USER_DROPPED".equals(text(latest, "payment_status")))) {
            result = result.withFailure(failureCode(latest), text(latest, "payment_message"));
        }
        return result;
    }

    @Override
    public void cancel(GatewayContext ctx, AttemptRef attempt) {
        ObjectNode body = Json.object();
        body.put("order_status", "TERMINATED");
        HttpResult result = send(ctx, "cancel", "PATCH", "/orders/" + safe(attempt.providerReference()), body, null);
        if (!result.ok() && result.status() >= 500) {
            result.requireSuccess();
        }
    }

    @Override
    public RefundResult refund(GatewayContext ctx, RefundCommand cmd) {
        String refundId = refundId(cmd.refundId());
        ObjectNode body = Json.object();
        body.put("refund_amount", new BigDecimal(Money.toMajorString(cmd.amountMinor(), cmd.currency())));
        body.put("refund_id", refundId);
        body.put("refund_note", cmd.reason() == null ? "Refund " + refundId : clean(cmd.reason(), 100));
        body.put("refund_speed", "STANDARD");
        JsonNode refund = send(ctx, "refund", "POST", "/orders/" + safe(cmd.providerReference()) + "/refunds", body,
                "fp-refund-" + cmd.refundId()).requireJson();
        return refundResult(refund, refundId);
    }

    @Override
    public Optional<RefundResult> fetchRefund(GatewayContext ctx, RefundCommand cmd) {
        String refundId = refundId(cmd.refundId());
        HttpResult result = send(ctx, "fetch_refund", "GET", "/orders/" + safe(cmd.providerReference()) + "/refunds/"
                + refundId, null, null);
        if (result.status() == 404) {
            return Optional.empty();
        }
        return Optional.of(refundResult(result.requireJson(), refundId));
    }

    @Override
    public List<WebhookEventData> parseWebhook(GatewayContext ctx, WebhookRequest request) {
        String timestamp = request.header("x-webhook-timestamp");
        String signature = request.header("x-webhook-signature");
        if (timestamp == null || signature == null) {
            throw new WebhookSignatureException("Missing Cashfree signature headers");
        }
        String expected = Hashing.hmacSha256Base64(ctx.require("secretKey"), timestamp + request.body());
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw new WebhookSignatureException("Cashfree signature mismatch");
        }
        JsonNode event = Json.tree(request.body());
        String type = text(event, "type");
        JsonNode data = event.path("data");
        if (type == null) {
            throw new WebhookSignatureException("Malformed Cashfree event");
        }
        if (type.startsWith("REFUND")) {
            JsonNode refund = data.path("refund");
            String status = text(refund, "refund_status");
            String eventId = "cf:" + type + ":" + text(refund, "cf_refund_id") + ":" + status;
            UUID refundId = fromRefundId(text(refund, "refund_id"));
            return List.of(WebhookEventData.refund(eventId, type, refundId, text(refund, "refund_id"),
                    refundResult(refund, text(refund, "refund_id"))));
        }
        JsonNode order = data.path("order");
        JsonNode payment = data.path("payment");
        String paymentStatus = text(payment, "payment_status");
        String eventId = "cf:" + type + ":" + text(payment, "cf_payment_id") + ":" + paymentStatus;
        UUID attemptId = uuidOrNull(textAt(order, "order_tags.fluxpay_attempt_id"));
        String orderId = text(order, "order_id");
        String currency = text(order, "order_currency");
        StatusResult status = switch (type) {
            case "PAYMENT_SUCCESS_WEBHOOK" -> StatusResult.of(GatewayPaymentStatus.SUCCEEDED, paymentStatus)
                    .withTransaction(text(payment, "cf_payment_id"),
                            payment.has("payment_amount") && currency != null
                                    ? Money.toMinor(payment.get("payment_amount").decimalValue(), currency) : null,
                            currency, methodFamily(text(payment, "payment_group")));
            case "PAYMENT_FAILED_WEBHOOK" -> StatusResult.of(GatewayPaymentStatus.PENDING, paymentStatus)
                    .withFailure(failureCode(payment), text(payment, "payment_message"));
            case "PAYMENT_USER_DROPPED_WEBHOOK" -> StatusResult.of(GatewayPaymentStatus.PENDING, paymentStatus)
                    .withFailure("user_dropped", "The customer left the payment page");
            default -> null;
        };
        if (status == null) {
            return List.of(WebhookEventData.ignored(eventId, type));
        }
        return List.of(WebhookEventData.payment(eventId, type, attemptId, orderId, status));
    }

    @Override
    public VerificationResult verifyCredentials(GatewayContext ctx) {
        HttpResult result = send(ctx, "verify", "GET", "/orders/fp_verify_" + compact(UUID.randomUUID()).substring(0, 12),
                null, null);
        if (result.status() == 404 || result.ok()) {
            return VerificationResult.ok("Connected to Cashfree " + (ctx.live() ? "production" : "sandbox") + ".");
        }
        if (result.status() == 401 || result.status() == 403) {
            return VerificationResult.failed("Cashfree rejected the App ID or secret key for the "
                    + (ctx.live() ? "production" : "sandbox") + " environment.");
        }
        return VerificationResult.failed("Cashfree returned HTTP " + result.status() + ".");
    }

    @Override
    public String credentialHint(Map<String, String> credentials) {
        return CredentialValues.mask(credentials.get("appId"));
    }

    // ------------------------------------------------------------------------------------------------------------

    private static RefundResult refundResult(JsonNode refund, String refundId) {
        String status = text(refund, "refund_status");
        GatewayRefundStatus normalized = switch (status == null ? "" : status) {
            case "SUCCESS" -> GatewayRefundStatus.SUCCEEDED;
            case "CANCELLED", "FAILED" -> GatewayRefundStatus.FAILED;
            default -> GatewayRefundStatus.PENDING;
        };
        return new RefundResult(normalized, refundId, normalized == GatewayRefundStatus.FAILED ? "refund_" + status.toLowerCase() : null,
                normalized == GatewayRefundStatus.FAILED ? text(refund, "status_description") : null, status);
    }

    private static String failureCode(JsonNode payment) {
        String code = textAt(payment, "error_details.error_code");
        if (code == null) code = textAt(payment, "error_details.error_reason");
        return code != null ? code : text(payment, "payment_status");
    }

    private static String paymentMethods(String method) {
        if (method == null) return null;
        return switch (method) {
            case "CARD" -> "cc,dc";
            case "UPI" -> "upi";
            case "NETBANKING" -> "nb";
            case "WALLET" -> "app";
            case "PAYLATER" -> "paylater";
            default -> null;
        };
    }

    private static String customerId(CustomerInfo customer, UUID paymentId) {
        if (customer != null && customer.id() != null) {
            String sanitized = customer.id().replaceAll("[^A-Za-z0-9_-]", "_");
            if (!sanitized.isEmpty()) return sanitized.length() > 50 ? sanitized.substring(0, 50) : sanitized;
        }
        String basis = customer != null && customer.phone() != null ? customer.phone()
                : customer != null && customer.email() != null ? customer.email() : paymentId.toString();
        return "cust_" + Hashing.sha256Hex(basis).substring(0, 24);
    }

    private static String phone(String phone) {
        if (phone == null) {
            throw new GatewayException(GatewayCode.CASHFREE, GatewayErrorKind.INVALID_REQUEST,
                    "Cashfree requires the customer's phone number");
        }
        String digits = phone.replaceAll("[^0-9+]", "");
        return digits.isEmpty() ? phone : digits;
    }

    private static String refundId(UUID refundId) {
        return "fpr_" + compact(refundId);
    }

    private static UUID fromRefundId(String value) {
        if (value == null || !value.startsWith("fpr_") || value.length() != 36) return null;
        String hex = value.substring(4);
        return uuidOrNull(hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-"
                + hex.substring(16, 20) + "-" + hex.substring(20));
    }

    private String baseUrl(GatewayContext ctx) {
        PayflowProperties.Cashfree config = properties.getProviders().getCashfree();
        return ctx.live() ? config.getLiveBaseUrl() : config.getTestBaseUrl();
    }

    private HttpResult send(GatewayContext ctx, String operation, String method, String path, JsonNode body, String idempotencyKey) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl(ctx) + path))
                .header("x-client-id", ctx.require("appId"))
                .header("x-client-secret", ctx.require("secretKey"))
                .header("x-api-version", properties.getProviders().getCashfree().getApiVersion())
                .header("Accept", "application/json");
        if (idempotencyKey != null) {
            builder.header("x-idempotency-key", idempotencyKey);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(Json.write(body)));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(GatewayCode.CASHFREE, operation, builder);
    }

    private static String safe(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_\\-]+")) {
            throw new GatewayException(GatewayCode.CASHFREE, GatewayErrorKind.INVALID_REQUEST, "Invalid Cashfree reference");
        }
        return value;
    }
}
