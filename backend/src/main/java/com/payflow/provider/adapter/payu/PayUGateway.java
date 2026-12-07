package com.payflow.provider.adapter.payu;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
import com.payflow.common.money.Money;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.http.GatewayHttpClient;
import com.payflow.provider.http.HttpResult;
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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.payflow.provider.adapter.AdapterSupport.*;

/**
 * PayU India hosted checkout: the customer's browser posts a hashed form to PayU's {@code _payment} page and
 * PayU posts the signed result back to FluxPay. Status, refunds and refund status use PayU's postservice API.
 */
@Component
public class PayUGateway implements PaymentGateway {

    private static final GatewayDescriptor DESCRIPTOR = new GatewayDescriptor(
            GatewayCode.PAYU, "PayU", "Hosted Checkout", NextActionType.FORM_POST,
            List.of(new CredentialField("merchantKey", "Merchant key", false, true, "",
                            "Dashboard → Developers → API keys (Test mode for sandbox)."),
                    new CredentialField("salt", "Salt (v1)", true, true, "",
                            "Also used to verify PayU's responses and webhooks.")),
            Set.of("INR"),
            Set.of("CARD", "UPI", "NETBANKING", "WALLET", "PAYLATER"),
            Set.of("name", "email", "phone"),
            false,
            "salt",
            List.of("Successful payment", "Failed payment", "Refund"),
            "https://docs.payu.in/docs/prebuilt-checkout-page-integration");

    private final GatewayHttpClient http;
    private final PayflowProperties properties;

    public PayUGateway(GatewayHttpClient http, PayflowProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    @Override
    public GatewayDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /** No API call: PayU payments start when the customer's browser submits the signed form. */
    @Override
    public CreateResult createPayment(GatewayContext ctx, CreatePaymentCommand cmd) {
        if (!"INR".equals(cmd.currency())) {
            throw new GatewayException(GatewayCode.PAYU, GatewayErrorKind.INVALID_REQUEST, "PayU India accepts INR only");
        }
        CustomerInfo customer = cmd.customer();
        if (customer == null || !customer.has("name") || !customer.has("email") || !customer.has("phone")) {
            throw new GatewayException(GatewayCode.PAYU, GatewayErrorKind.INVALID_REQUEST,
                    "PayU requires the customer's name, email and phone");
        }
        String key = ctx.require("merchantKey");
        String salt = ctx.require("salt");
        String txnId = transactionId(cmd.attemptId());
        String amount = Money.toMajorString(cmd.amountMinor(), cmd.currency());
        String productInfo = clean(cmd.description() != null ? cmd.description() : "Order " + cmd.orderId(), 100);
        String firstName = clean(customer.name(), 60);
        String email = clean(customer.email(), 100);
        String udf1 = cmd.paymentId().toString();
        String udf2 = cmd.attemptId().toString();
        String hash = Hashing.sha512Hex(String.join("|", key, txnId, amount, productInfo, firstName, email, udf1, udf2,
                "", "", "", "", "", "", "", "", salt));

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("key", key);
        fields.put("txnid", txnId);
        fields.put("amount", amount);
        fields.put("productinfo", productInfo);
        fields.put("firstname", firstName);
        fields.put("email", email);
        fields.put("phone", customer.phone().replaceAll("[^0-9]", ""));
        fields.put("surl", cmd.returnUrl());
        fields.put("furl", cmd.returnUrl());
        fields.put("udf1", udf1);
        fields.put("udf2", udf2);
        String method = enforcedMethod(cmd.paymentMethod());
        if (method != null) {
            fields.put("enforce_paymethod", method);
        }
        fields.put("hash", hash);
        return new CreateResult(txnId, NextAction.formPost(baseUrl(ctx) + "/_payment", fields), "form_ready");
    }

    @Override
    public StatusResult fetchStatus(GatewayContext ctx, AttemptRef attempt) {
        JsonNode response = command(ctx, "fetch_status", "verify_payment", attempt.providerReference(), Map.of());
        JsonNode details = response.path("transaction_details").path(attempt.providerReference());
        if (details.isMissingNode() || details.isNull() || "Not Found".equalsIgnoreCase(text(details, "status"))) {
            return StatusResult.of(GatewayPaymentStatus.PENDING, "not_found");
        }
        return transactionStatus(details.path("status").asText(""), text(details, "unmappedstatus"),
                text(details, "mihpayid"), firstNonNull(text(details, "transaction_amount"), text(details, "amt")),
                text(details, "mode"), text(details, "error_code"), firstNonNull(text(details, "error_Message"),
                        text(details, "field9")));
    }

    @Override
    public RefundResult refund(GatewayContext ctx, RefundCommand cmd) {
        if (cmd.providerTransactionId() == null) {
            throw new GatewayException(GatewayCode.PAYU, GatewayErrorKind.INVALID_REQUEST,
                    "PayU refunds need the PayU payment id (mihpayid), which is recorded when the payment succeeds");
        }
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("var2", "FPR" + compact(cmd.refundId()).substring(0, 20));
        extra.put("var3", Money.toMajorString(cmd.amountMinor(), cmd.currency()));
        JsonNode response = command(ctx, "refund", "cancel_refund_transaction", cmd.providerTransactionId(), extra);
        String requestId = text(response, "request_id");
        if (response.path("status").asInt(0) == 1 && requestId != null) {
            return RefundResult.of(GatewayRefundStatus.PENDING, requestId, text(response, "msg"));
        }
        return new RefundResult(GatewayRefundStatus.FAILED, requestId, "refund_rejected",
                "PayU rejected the refund: " + text(response, "msg"), text(response, "msg"));
    }

    @Override
    public Optional<RefundResult> fetchRefund(GatewayContext ctx, RefundCommand cmd) {
        if (cmd.providerRefundReference() == null) {
            return Optional.empty();
        }
        JsonNode response = command(ctx, "fetch_refund", "check_action_status", cmd.providerRefundReference(), Map.of());
        String status = findStatus(response.path("transaction_details"));
        if (status == null) {
            return Optional.empty();
        }
        GatewayRefundStatus normalized = switch (status.toLowerCase()) {
            case "success" -> GatewayRefundStatus.SUCCEEDED;
            case "failure", "failed" -> GatewayRefundStatus.FAILED;
            default -> GatewayRefundStatus.PENDING;
        };
        return Optional.of(new RefundResult(normalized, cmd.providerRefundReference(),
                normalized == GatewayRefundStatus.FAILED ? "refund_failed" : null, null, status));
    }

    @Override
    public List<WebhookEventData> parseWebhook(GatewayContext ctx, WebhookRequest request) {
        Map<String, String> params = request.formParams() != null && !request.formParams().isEmpty()
                ? request.formParams() : flatten(Json.tree(request.body()));
        if (params.get("hash") == null || params.get("txnid") == null) {
            throw new WebhookSignatureException("Malformed PayU notification");
        }
        if (!reverseHashMatches(ctx, params)) {
            throw new WebhookSignatureException("PayU hash mismatch");
        }
        String status = params.getOrDefault("status", "");
        String eventId = "payu:" + params.get("mihpayid") + ":" + status + ":" + params.getOrDefault("unmappedstatus", "");
        StatusResult result = transactionStatus(status, params.get("unmappedstatus"), params.get("mihpayid"),
                params.get("amount"), params.get("mode"), params.get("error"), params.get("error_Message"));
        return List.of(WebhookEventData.payment(eventId, "payment." + status, uuidOrNull(params.get("udf2")),
                params.get("txnid"), result));
    }

    @Override
    public Optional<StatusResult> parseReturn(GatewayContext ctx, AttemptRef attempt, Map<String, String> params) {
        if (params.get("hash") == null || !attempt.providerReference().equals(params.get("txnid"))
                || !reverseHashMatches(ctx, params)) {
            return Optional.empty();
        }
        return Optional.of(transactionStatus(params.getOrDefault("status", ""), params.get("unmappedstatus"),
                params.get("mihpayid"), params.get("amount"), params.get("mode"), params.get("error"),
                params.get("error_Message")));
    }

    @Override
    public VerificationResult verifyCredentials(GatewayContext ctx) {
        HttpResult result = post(ctx, "verify", "verify_payment", "FPVERIFY" + compact(UUID.randomUUID()).substring(0, 12), Map.of());
        JsonNode body = result.json();
        String message = body.isMissingNode() ? result.body() : text(body, "msg");
        if (result.ok() && !body.isMissingNode() && (message == null || !message.toLowerCase().contains("invalid"))) {
            return VerificationResult.ok("Connected to PayU " + (ctx.live() ? "production" : "test") + ".");
        }
        return VerificationResult.failed("PayU rejected the merchant key or salt"
                + (message != null ? ": " + clean(message, 120) : "."));
    }

    @Override
    public String credentialHint(Map<String, String> credentials) {
        return credentials.get("merchantKey");
    }

    // ------------------------------------------------------------------------------------------------------------

    static String transactionId(UUID attemptId) {
        return "FP" + compact(attemptId).substring(0, 23);
    }

    private StatusResult transactionStatus(String status, String unmapped, String mihpayid, String amount, String mode,
                                           String errorCode, String errorMessage) {
        String raw = status + (unmapped != null ? "/" + unmapped : "");
        Long minor = parseAmount(amount);
        StatusResult result = switch (status.toLowerCase()) {
            case "success" -> StatusResult.of(GatewayPaymentStatus.SUCCEEDED, raw);
            case "pending" -> StatusResult.of(GatewayPaymentStatus.PROCESSING, raw);
            case "failure", "failed" -> "usercancelled".equalsIgnoreCase(unmapped)
                    ? StatusResult.of(GatewayPaymentStatus.CANCELLED, raw)
                    : StatusResult.of(GatewayPaymentStatus.FAILED, raw);
            default -> StatusResult.of(GatewayPaymentStatus.PENDING, raw);
        };
        result = result.withTransaction(mihpayid, minor, "INR", methodFamily(mode));
        if (result.status() == GatewayPaymentStatus.FAILED || result.status() == GatewayPaymentStatus.CANCELLED) {
            result = result.withFailure(errorCode != null ? errorCode : unmapped, errorMessage);
        }
        return result;
    }

    /** Reverse hash: sha512(SALT|status||||||udf5|udf4|udf3|udf2|udf1|email|firstname|productinfo|amount|txnid|key). */
    private boolean reverseHashMatches(GatewayContext ctx, Map<String, String> p) {
        String salt = ctx.require("salt");
        String key = ctx.require("merchantKey");
        String sequence = String.join("|", salt, p.getOrDefault("status", ""), "", "", "", "", "",
                p.getOrDefault("udf5", ""), p.getOrDefault("udf4", ""), p.getOrDefault("udf3", ""),
                p.getOrDefault("udf2", ""), p.getOrDefault("udf1", ""), p.getOrDefault("email", ""),
                p.getOrDefault("firstname", ""), p.getOrDefault("productinfo", ""), p.getOrDefault("amount", ""),
                p.getOrDefault("txnid", ""), key);
        if (p.get("additionalCharges") != null && !p.get("additionalCharges").isBlank()) {
            sequence = p.get("additionalCharges") + "|" + sequence;
        }
        return Hashing.constantTimeEquals(Hashing.sha512Hex(sequence), p.get("hash").toLowerCase());
    }

    private JsonNode command(GatewayContext ctx, String operation, String command, String var1, Map<String, String> extra) {
        HttpResult result = post(ctx, operation, command, var1, extra).requireSuccess();
        JsonNode body = result.json();
        if (body.isMissingNode()) {
            throw new GatewayException(GatewayCode.PAYU, GatewayErrorKind.UNEXPECTED_RESPONSE,
                    "PayU returned a non-JSON response for " + command);
        }
        String message = text(body, "msg");
        if (message != null && message.toLowerCase().contains("invalid hash")) {
            throw new GatewayException(GatewayCode.PAYU, GatewayErrorKind.AUTHENTICATION, "PayU rejected the API hash");
        }
        return body;
    }

    private HttpResult post(GatewayContext ctx, String operation, String command, String var1, Map<String, String> extra) {
        String key = ctx.require("merchantKey");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("key", key);
        form.put("command", command);
        form.put("var1", var1);
        form.putAll(extra);
        form.put("hash", Hashing.sha512Hex(key + "|" + command + "|" + var1 + "|" + ctx.require("salt")));
        PayflowProperties.PayU config = properties.getProviders().getPayu();
        String url = ctx.live() ? config.getLiveInfoUrl() : config.getTestInfoUrl();
        return http.send(GatewayCode.PAYU, operation, HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GatewayHttpClient.form(form))));
    }

    private String baseUrl(GatewayContext ctx) {
        PayflowProperties.PayU config = properties.getProviders().getPayu();
        return ctx.live() ? config.getLiveBaseUrl() : config.getTestBaseUrl();
    }

    private static String enforcedMethod(String method) {
        if (method == null) return null;
        return switch (method) {
            case "CARD" -> "creditcard|debitcard";
            case "UPI" -> "upi";
            case "NETBANKING" -> "netbanking";
            case "WALLET" -> "cashcard";
            default -> null;
        };
    }

    private static String findStatus(JsonNode node) {
        if (node == null || node.isMissingNode()) return null;
        if (node.isObject()) {
            if (node.has("status") && node.get("status").isTextual()) return node.get("status").asText();
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                String found = findStatus(it.next());
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Map<String, String> flatten(JsonNode node) {
        Map<String, String> map = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(e -> {
                if (e.getValue().isValueNode()) map.put(e.getKey(), e.getValue().asText());
            });
        }
        return map;
    }

    private static Long parseAmount(String amount) {
        if (amount == null || amount.isBlank()) return null;
        try {
            return Money.toMinor(new BigDecimal(amount.strip()), "INR");
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }
}
