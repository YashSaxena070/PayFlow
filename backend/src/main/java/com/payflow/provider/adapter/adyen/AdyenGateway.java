package com.payflow.provider.adapter.adyen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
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

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static com.payflow.provider.adapter.AdapterSupport.*;

/**
 * Adyen Pay by Link through the Checkout API (v71). The customer pays on Adyen's hosted page; the final
 * result arrives as a standard (HMAC signed) notification and the link's status can be polled.
 */
@Component
public class AdyenGateway implements PaymentGateway {

    static final String API_VERSION = "v71";
    private static final Pattern LIVE_PREFIX = Pattern.compile("[A-Za-z0-9-]{4,80}");

    private static final GatewayDescriptor DESCRIPTOR = new GatewayDescriptor(
            GatewayCode.ADYEN, "Adyen", "Pay by Link", NextActionType.REDIRECT,
            List.of(new CredentialField("apiKey", "API key", true, true, "",
                            "Customer Area → Developers → API credentials (ws_...). Needs the Checkout webservice role."),
                    new CredentialField("merchantAccount", "Merchant account", false, true, "",
                            "The merchant account code payments are booked on."),
                    new CredentialField("hmacKey", "Notification HMAC key", true, false, "",
                            "From the Standard webhook you create for this endpoint. Without it notifications are rejected."),
                    new CredentialField("liveUrlPrefix", "Live URL prefix", false, false, "",
                            "Live only: the prefix of your live Checkout endpoint (Developers → API URLs).")),
            Set.of("USD", "EUR", "GBP", "INR", "AUD", "CAD", "SGD", "JPY", "CHF", "SEK", "NOK", "DKK", "NZD",
                    "HKD", "AED", "BRL", "MXN", "PLN"),
            Set.of("CARD", "WALLET", "BANK_TRANSFER", "PAYLATER"),
            Set.of(),
            false,
            "hmacKey",
            List.of("AUTHORISATION", "REFUND", "REFUND_FAILED", "REFUNDED_REVERSED"),
            "https://docs.adyen.com/unified-commerce/pay-by-link/create-payment-links/api");

    private final GatewayHttpClient http;
    private final PayflowProperties properties;
    private final Clock clock;

    public AdyenGateway(GatewayHttpClient http, PayflowProperties properties, Clock clock) {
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
        Instant expiresAt = clamp(cmd.expiresAt(), now.plus(Duration.ofMinutes(15)), now.plus(Duration.ofDays(69)))
                .truncatedTo(ChronoUnit.SECONDS);
        ObjectNode body = Json.object();
        body.put("reference", cmd.attemptId().toString());
        body.put("merchantAccount", ctx.require("merchantAccount"));
        body.set("amount", amount(cmd.amountMinor(), cmd.currency()));
        body.put("description", clean(cmd.description() != null ? cmd.description() : "Order " + cmd.orderId(), 280));
        body.put("returnUrl", cmd.returnUrl());
        body.put("expiresAt", expiresAt.toString());
        body.put("reusable", false);
        body.put("merchantOrderReference", clean(cmd.orderId(), 80));
        CustomerInfo customer = cmd.customer();
        if (customer != null) {
            if (customer.has("email")) body.put("shopperEmail", customer.email());
            if (customer.has("phone")) body.put("telephoneNumber", customer.phone());
            if (customer.id() != null && !customer.id().isBlank()) body.put("shopperReference", clean(customer.id(), 80));
            if (customer.has("name")) {
                String[] parts = customer.name().strip().split("\\s+", 2);
                ObjectNode name = body.putObject("shopperName");
                name.put("firstName", clean(parts[0], 80));
                name.put("lastName", parts.length > 1 ? clean(parts[1], 80) : "");
            }
        }
        String methods = allowedMethods(cmd.paymentMethod());
        if (methods != null) {
            body.putArray("allowedPaymentMethods").add(methods);
        }
        ObjectNode metadata = body.putObject("metadata");
        metadata.put("fluxpay_payment_id", cmd.paymentId().toString());
        metadata.put("fluxpay_attempt", String.valueOf(cmd.attemptNumber()));
        if (cmd.metadata() != null) {
            cmd.metadata().entrySet().stream().limit(18).forEach(e ->
                    metadata.put(clean(e.getKey(), 20), clean(e.getValue(), 80)));
        }

        JsonNode link = call(ctx, "create_payment", "/paymentLinks", "POST", body, "fp-" + cmd.attemptId()).requireJson();
        String id = text(link, "id");
        String url = text(link, "url");
        if (id == null || url == null) {
            throw new GatewayException(GatewayCode.ADYEN, GatewayErrorKind.UNEXPECTED_RESPONSE,
                    "Adyen did not return a payment link");
        }
        return new CreateResult(id, NextAction.redirect(url), text(link, "status"));
    }

    @Override
    public StatusResult fetchStatus(GatewayContext ctx, AttemptRef attempt) {
        JsonNode link = call(ctx, "fetch_status", "/paymentLinks/" + GatewayHttpClient.urlEncode(attempt.providerReference()),
                "GET", null, null).requireJson();
        String status = link.path("status").asText("");
        GatewayPaymentStatus normalized = switch (status) {
            case "completed", "paid" -> GatewayPaymentStatus.SUCCEEDED;
            case "paymentPending" -> GatewayPaymentStatus.PROCESSING;
            case "expired" -> GatewayPaymentStatus.EXPIRED;
            default -> GatewayPaymentStatus.PENDING;
        };
        StatusResult result = StatusResult.of(normalized, status);
        if (normalized == GatewayPaymentStatus.SUCCEEDED) {
            JsonNode amount = link.path("amount");
            result = result.withTransaction(null, longOrNull(amount, "value"), text(amount, "currency"), null);
        }
        return result;
    }

    @Override
    public void cancel(GatewayContext ctx, AttemptRef attempt) {
        ObjectNode body = Json.object();
        body.put("status", "expired");
        HttpResult result = call(ctx, "cancel", "/paymentLinks/" + GatewayHttpClient.urlEncode(attempt.providerReference()),
                "PATCH", body, null);
        if (!result.ok() && result.status() != 422) {
            result.requireSuccess();
        }
    }

    @Override
    public RefundResult refund(GatewayContext ctx, RefundCommand cmd) {
        if (cmd.providerTransactionId() == null) {
            throw new GatewayException(GatewayCode.ADYEN, GatewayErrorKind.INVALID_REQUEST,
                    "Adyen refunds need the payment's pspReference, which arrives with the AUTHORISATION notification."
                            + " Configure the Adyen webhook and HMAC key, then retry.");
        }
        ObjectNode body = Json.object();
        body.put("merchantAccount", ctx.require("merchantAccount"));
        body.set("amount", amount(cmd.amountMinor(), cmd.currency()));
        body.put("reference", cmd.refundId().toString());
        JsonNode response = call(ctx, "refund", "/payments/" + GatewayHttpClient.urlEncode(cmd.providerTransactionId())
                + "/refunds", "POST", body, "fp-refund-" + cmd.refundId()).requireJson();
        return RefundResult.of(GatewayRefundStatus.PENDING, text(response, "pspReference"), text(response, "status"));
    }

    /** Adyen has no refund lookup API: the outcome arrives as a REFUND notification. */
    @Override
    public Optional<RefundResult> fetchRefund(GatewayContext ctx, RefundCommand cmd) {
        return Optional.empty();
    }

    @Override
    public List<WebhookEventData> parseWebhook(GatewayContext ctx, WebhookRequest request) {
        String hmacKey = ctx.get("hmacKey");
        if (hmacKey == null) {
            throw new WebhookSignatureException("No Adyen HMAC key is configured for this connector");
        }
        byte[] key;
        try {
            key = HexFormat.of().parseHex(hmacKey.strip());
        } catch (IllegalArgumentException e) {
            throw new WebhookSignatureException("The configured Adyen HMAC key is not hexadecimal");
        }
        JsonNode root = Json.tree(request.body());
        JsonNode items = root.path("notificationItems");
        if (!items.isArray() || items.isEmpty()) {
            throw new WebhookSignatureException("Malformed Adyen notification");
        }
        String merchantAccount = ctx.get("merchantAccount");
        List<WebhookEventData> events = new ArrayList<>();
        for (JsonNode wrapper : items) {
            JsonNode item = wrapper.path("NotificationRequestItem");
            if (!signatureMatches(key, item)) {
                throw new WebhookSignatureException("Adyen HMAC signature mismatch");
            }
            if (merchantAccount != null && !merchantAccount.equals(text(item, "merchantAccountCode"))) {
                events.add(WebhookEventData.ignored(eventId(item), "adyen." + text(item, "eventCode")));
                continue;
            }
            events.add(normalize(item));
        }
        return events;
    }

    @Override
    public String webhookAck() {
        return "[accepted]";
    }

    @Override
    public VerificationResult verifyCredentials(GatewayContext ctx) {
        ObjectNode body = Json.object();
        body.put("merchantAccount", ctx.require("merchantAccount"));
        HttpResult result = call(ctx, "verify", "/paymentMethods", "POST", body, null);
        if (result.ok()) {
            int methods = result.json().path("paymentMethods").size();
            return VerificationResult.ok("Connected to Adyen " + (ctx.live() ? "live" : "test") + " ("
                    + methods + " payment methods enabled for " + ctx.get("merchantAccount") + ").");
        }
        if (result.status() == 401 || result.status() == 403) {
            return VerificationResult.failed("Adyen rejected the API key, or it lacks the Checkout webservice role.");
        }
        String message = text(result.json(), "message");
        return VerificationResult.failed("Adyen returned HTTP " + result.status()
                + (message != null ? ": " + clean(message, 160) : "."));
    }

    @Override
    public String credentialHint(Map<String, String> credentials) {
        return credentials.get("merchantAccount");
    }

    // ------------------------------------------------------------------------------------------------------------

    private WebhookEventData normalize(JsonNode item) {
        String eventCode = item.path("eventCode").asText("");
        boolean success = "true".equalsIgnoreCase(item.path("success").asText());
        String psp = text(item, "pspReference");
        String reason = text(item, "reason");
        String id = eventId(item);
        String type = "adyen." + eventCode;
        JsonNode amount = item.path("amount");
        switch (eventCode) {
            case "AUTHORISATION" -> {
                String linkId = textAt(item, "additionalData.paymentLinkId");
                StatusResult status = success
                        ? StatusResult.of(GatewayPaymentStatus.SUCCEEDED, "AUTHORISATION:true")
                        .withTransaction(psp, longOrNull(amount, "value"), text(amount, "currency"),
                                methodFamily(text(item, "paymentMethod")))
                        // A refused authorisation leaves the link open for another try.
                        : StatusResult.of(GatewayPaymentStatus.PENDING, "AUTHORISATION:false")
                        .withFailure("refused", reason);
                return WebhookEventData.payment(id, type, uuidOrNull(text(item, "merchantReference")), linkId, status);
            }
            case "REFUND" -> {
                RefundResult result = success
                        ? RefundResult.of(GatewayRefundStatus.SUCCEEDED, psp, "REFUND:true")
                        : new RefundResult(GatewayRefundStatus.FAILED, psp, "refund_failed", reason, "REFUND:false");
                return WebhookEventData.refund(id, type, uuidOrNull(text(item, "merchantReference")), psp, result);
            }
            case "REFUND_FAILED", "REFUNDED_REVERSED" -> {
                RefundResult result = new RefundResult(GatewayRefundStatus.FAILED, psp, "refund_failed",
                        reason != null ? reason : "Adyen reported " + eventCode, eventCode);
                return WebhookEventData.refund(id, type, uuidOrNull(text(item, "merchantReference")), psp, result);
            }
            default -> {
                return WebhookEventData.ignored(id, type);
            }
        }
    }

    /** HMAC-SHA256 over pspReference:originalReference:merchantAccountCode:merchantReference:value:currency:eventCode:success. */
    static boolean signatureMatches(byte[] key, JsonNode item) {
        String expected = textAt(item, "additionalData.hmacSignature");
        if (expected == null) {
            return false;
        }
        JsonNode amount = item.path("amount");
        String payload = String.join(":",
                nz(text(item, "pspReference")), nz(text(item, "originalReference")),
                nz(text(item, "merchantAccountCode")), nz(text(item, "merchantReference")),
                amount.path("value").isMissingNode() ? "" : amount.path("value").asText(),
                nz(text(amount, "currency")), nz(text(item, "eventCode")), nz(text(item, "success")));
        String actual = Base64.getEncoder().encodeToString(Hashing.hmacSha256(key, payload));
        return Hashing.constantTimeEquals(actual, expected);
    }

    private static String eventId(JsonNode item) {
        return "adyen:" + text(item, "eventCode") + ":" + text(item, "pspReference") + ":" + text(item, "success");
    }

    private HttpResult call(GatewayContext ctx, String operation, String path, String method, JsonNode body,
                            String idempotencyKey) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl(ctx) + path))
                .header("X-API-Key", ctx.require("apiKey"))
                .header("Accept", "application/json");
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(Json.write(body)));
        }
        return http.send(GatewayCode.ADYEN, operation, builder);
    }

    String baseUrl(GatewayContext ctx) {
        if (!ctx.live()) {
            return properties.getProviders().getAdyen().getTestBaseUrl() + "/" + API_VERSION;
        }
        String prefix = ctx.require("liveUrlPrefix").strip();
        if (!LIVE_PREFIX.matcher(prefix).matches()) {
            throw new GatewayException(GatewayCode.ADYEN, GatewayErrorKind.CONFIGURATION,
                    "The Adyen live URL prefix may contain only letters, digits and dashes");
        }
        return "https://" + prefix + "-checkout-live.adyenpayments.com/checkout/" + API_VERSION;
    }

    private static ObjectNode amount(long minor, String currency) {
        ObjectNode amount = Json.object();
        amount.put("value", minor);
        amount.put("currency", currency);
        return amount;
    }

    private static String allowedMethods(String method) {
        if (method == null) return null;
        return switch (method) {
            case "CARD" -> "scheme";
            case "UPI" -> "upi_collect";
            case "PAYLATER" -> "klarna";
            default -> null;
        };
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
