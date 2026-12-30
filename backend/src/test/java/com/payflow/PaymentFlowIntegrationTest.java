package com.payflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.payflow.common.crypto.Hashing;
import com.payflow.common.json.Json;
import com.payflow.notification.service.WebhookDispatcher;
import com.payflow.notification.service.WebhookSigner;
import com.payflow.outbox.service.OutboxRelay;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Drives the public API end to end against an H2 database migrated by Flyway, with Stripe played by a local mock
 * server: connector setup, payment creation and idempotency, signed gateway webhooks, refunds, signed merchant
 * webhooks, events, reconciliation, analytics, API key scopes and tenant isolation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentFlowIntegrationTest {

    private static final String STRIPE_KEY = "sk_" + "test_" + "51IntegrationSuiteKey9f3a";
    private static final String STRIPE_WEBHOOK_SECRET = "wh" + "sec_" + "IntegrationSuiteSigningKey77";
    private static final String PASSWORD = "Tr0ub4dor&3-Horse-Battery";

    private static final MockWebServer stripe = new MockWebServer();
    private static final MockWebServer receiver = new MockWebServer();
    private static final StripeStub stripeStub = new StripeStub();
    private static final AtomicInteger merchants = new AtomicInteger();

    static {
        try {
            stripe.setDispatcher(stripeStub);
            stripe.start();
            receiver.setDispatcher(new Dispatcher() {
                @Override
                public MockResponse dispatch(RecordedRequest request) {
                    return new MockResponse().setResponseCode(200).setBody("ok");
                }
            });
            receiver.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("payflow.providers.stripe.base-url", () -> stripe.url("/").toString());
    }

    @AfterAll
    static void stopServers() throws IOException {
        stripe.shutdown();
        receiver.shutdown();
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private OutboxRelay relay;
    @Autowired
    private WebhookDispatcher dispatcher;

    // ------------------------------------------------------------------------------------------------------------

    @Test
    void paymentLifecycleFromCreationToRefundWithSignedMerchantWebhooks() throws Exception {
        String token = register();
        String connectorId = configureStripe(token);

        JsonNode endpoint = call(post("/api/v1/webhook-endpoints").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("url", receiver.url("/hooks/fluxpay").toString(), "events", List.of("*")))),
                201);
        String signingSecret = endpoint.path("data").path("secret").asText();
        assertThat(signingSecret).startsWith("whsec_");

        String paymentBody = Json.write(Map.of("amount", 49_900, "currency", "USD", "orderId", "ORD-1001",
                "description", "Annual plan", "customer", Map.of("name", "Asha Rao", "email", "asha@example.com"),
                "returnUrl", "https://shop.example.com/orders/1001", "metadata", Map.of("cart", "c_77")));
        MvcResult created = mvc.perform(post("/api/v1/payments").header("Authorization", bearer(token))
                .header("Idempotency-Key", "order-1001-attempt-1").contentType(MediaType.APPLICATION_JSON)
                .content(paymentBody)).andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        JsonNode payment = Json.tree(created.getResponse().getContentAsString()).path("data");
        String paymentId = payment.path("id").asText();
        assertThat(payment.path("status").asText()).isEqualTo("REQUIRES_ACTION");
        assertThat(payment.path("connector").asText()).isEqualTo("stripe");
        assertThat(payment.path("nextAction").path("url").asText()).startsWith("https://checkout.stripe.com/c/pay/cs_test_");
        assertThat(payment.path("checkoutUrl").asText()).startsWith("http://checkout.fluxpay.test/pay/" + paymentId + "#pcs_");
        assertThat(payment.path("routing").path("summary").asText()).isNotBlank();
        String attemptId = payment.path("attempts").path(0).path("id").asText();
        String sessionId = stripeStub.sessionForAttempt(attemptId);
        assertThat(sessionId).isNotNull();

        // Same key and body: the stored payment is returned, nothing new is created at Stripe.
        int sessionsBefore = stripeStub.sessionCount();
        MvcResult replay = mvc.perform(post("/api/v1/payments").header("Authorization", bearer(token))
                .header("Idempotency-Key", "order-1001-attempt-1").contentType(MediaType.APPLICATION_JSON)
                .content(paymentBody)).andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(Json.tree(replay.getResponse().getContentAsString()).path("data").path("id").asText()).isEqualTo(paymentId);
        assertThat(stripeStub.sessionCount()).isEqualTo(sessionsBefore);

        // Same key, different request: rejected.
        call(post("/api/v1/payments").header("Authorization", bearer(token)).header("Idempotency-Key", "order-1001-attempt-1")
                .contentType(MediaType.APPLICATION_JSON).content(paymentBody.replace("49900", "50000")), 409);

        // A forged gateway webhook is rejected and changes nothing.
        String paidEvent = sessionEvent("evt_paid_1", "checkout.session.completed", sessionId, attemptId, 49_900);
        call(post("/api/v1/webhooks/stripe/" + connectorId).contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64))
                .content(paidEvent), 401);
        assertThat(getPayment(token, paymentId).path("status").asText()).isEqualTo("REQUIRES_ACTION");

        // The signed webhook settles the payment; a redelivery of the same event is harmless.
        stripeStub.markPaid(sessionId);
        sendStripeWebhook(connectorId, paidEvent);
        sendStripeWebhook(connectorId, paidEvent);
        JsonNode paid = getPayment(token, paymentId);
        assertThat(paid.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(paid.path("amountRefundable").asLong()).isEqualTo(49_900);
        assertThat(paid.path("attempts").path(0).path("status").asText()).isEqualTo("SUCCEEDED");

        // Partial refund: Stripe answers pending, then its webhook confirms it.
        JsonNode refund = call(post("/api/v1/payments/" + paymentId + "/refunds").header("Authorization", bearer(token))
                .header("Idempotency-Key", "refund-1001-1").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("amount", 10_000, "reason", "requested_by_customer"))), 201).path("data");
        String refundId = refund.path("id").asText();
        assertThat(refund.path("status").asText()).isEqualTo("PENDING");
        String stripeRefundId = stripeStub.refundFor(refundId);
        stripeStub.markRefunded(stripeRefundId);
        sendStripeWebhook(connectorId, refundEvent("evt_refund_1", stripeRefundId, refundId));
        assertThat(call(get("/api/v1/refunds/" + refundId).header("Authorization", bearer(token)), 200)
                .path("data").path("status").asText()).isEqualTo("SUCCEEDED");
        JsonNode refunded = getPayment(token, paymentId);
        assertThat(refunded.path("amountRefunded").asLong()).isEqualTo(10_000);
        assertThat(refunded.path("amountRefundable").asLong()).isEqualTo(39_900);

        // Events reach the merchant endpoint signed with its secret.
        relay.relayDue();
        dispatcher.dispatchDue();
        Set<String> delivered = new HashSet<>();
        RecordedRequest hook;
        while ((hook = receiver.takeRequest(2, TimeUnit.SECONDS)) != null) {
            String body = hook.getBody().readUtf8();
            assertThat(WebhookSigner.verify(signingSecret, hook.getHeader("FluxPay-Signature"), body,
                    Instant.now().getEpochSecond(), 300)).as("signature of %s", hook.getHeader("FluxPay-Event-Type")).isTrue();
            JsonNode event = Json.tree(body);
            assertThat(event.path("id").asText()).isEqualTo(hook.getHeader("FluxPay-Event-Id"));
            delivered.add(event.path("type").asText());
        }
        assertThat(delivered).contains("payment.created", "payment.requires_action", "payment.succeeded",
                "refund.created", "refund.succeeded");
        JsonNode deliveries = call(get("/api/v1/webhook-deliveries").header("Authorization", bearer(token)), 200)
                .path("data").path("items");
        assertThat(deliveries.size()).isGreaterThanOrEqualTo(5);
        deliveries.forEach(d -> assertThat(d.path("status").asText()).isEqualTo("SUCCEEDED"));

        JsonNode events = call(get("/api/v1/events?objectId=" + paymentId).header("Authorization", bearer(token)), 200)
                .path("data").path("items");
        List<String> types = new ArrayList<>();
        events.forEach(e -> types.add(e.path("type").asText()));
        assertThat(types).contains("payment.created", "payment.succeeded");

        JsonNode timeline = call(get("/api/v1/payments/" + paymentId + "/timeline").header("Authorization", bearer(token)), 200);
        assertThat(timeline.path("data").size()).isGreaterThan(2);

        JsonNode analytics = call(get("/api/v1/analytics/overview?range=7d&timezone=Asia/Kolkata")
                .header("Authorization", bearer(token)), 200).path("data");
        assertThat(analytics.path("currency").asText()).isEqualTo("USD");
        assertThat(analytics.path("totals").path("payments").asLong()).isEqualTo(1);
        assertThat(analytics.path("totals").path("succeeded").asLong()).isEqualTo(1);
        assertThat(analytics.path("totals").path("grossVolumeMinor").asLong()).isEqualTo(49_900);
        assertThat(analytics.path("totals").path("refundedMinor").asLong()).isEqualTo(10_000);
        assertThat(analytics.path("connectors").path(0).path("connector").asText()).isEqualTo("stripe");
        assertThat(analytics.path("series").size()).isBetween(7, 8);
        long seriesTotal = 0;
        for (JsonNode point : analytics.path("series")) {
            seriesTotal += point.path("volumeMinor").asLong();
        }
        assertThat(seriesTotal).isEqualTo(49_900);
    }

    @Test
    void amountMismatchIsHeldForReviewAndSettledByAnOperator() throws Exception {
        String token = register();
        String connectorId = configureStripe(token);
        JsonNode payment = createPayment(token, 25_000, "order-mismatch-1");
        String paymentId = payment.path("id").asText();
        String attemptId = payment.path("attempts").path(0).path("id").asText();
        String sessionId = stripeStub.sessionForAttempt(attemptId);

        stripeStub.markPaid(sessionId);
        sendStripeWebhook(connectorId, sessionEvent("evt_mismatch_1", "checkout.session.completed", sessionId,
                attemptId, 20_000));

        JsonNode held = getPayment(token, paymentId);
        assertThat(held.path("status").asText()).isEqualTo("PROCESSING");
        JsonNode cases = call(get("/api/v1/reconciliation/cases?status=OPEN").header("Authorization", bearer(token)), 200)
                .path("data").path("items");
        assertThat(cases.size()).isEqualTo(1);
        assertThat(cases.path(0).path("type").asText()).isEqualTo("AMOUNT_MISMATCH");
        String caseId = cases.path(0).path("id").asText();

        call(post("/api/v1/reconciliation/cases/" + caseId + "/resolve").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"resolution\":\"DISMISS\"}"), 400);
        JsonNode resolved = call(post("/api/v1/reconciliation/cases/" + caseId + "/resolve")
                .header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resolution\":\"MARK_SUCCEEDED\",\"reason\":\"Customer paid 200.00 by agreement\"}"), 200)
                .path("data");
        assertThat(resolved.path("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.path("resolution").asText()).isEqualTo("MARK_SUCCEEDED");
        assertThat(getPayment(token, paymentId).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(call(get("/api/v1/reconciliation/summary").header("Authorization", bearer(token)), 200)
                .path("data").path("open").asLong()).isZero();
    }

    @Test
    void merchantsAreIsolatedAndApiKeysAreLimitedToTheirScopes() throws Exception {
        String tokenA = register();
        configureStripe(tokenA);
        String paymentId = createPayment(tokenA, 1_500, "order-tenant-1").path("id").asText();

        String tokenB = register();
        call(get("/api/v1/payments/" + paymentId).header("Authorization", bearer(tokenB)), 404);
        assertThat(call(get("/api/v1/payments").header("Authorization", bearer(tokenB)), 200)
                .path("data").path("items").size()).isZero();

        call(get("/api/v1/payments"), 401);
        call(get("/api/v1/payments").header("Authorization", "Bearer pf_test_notARealKey"), 401);

        String readOnlyKey = call(post("/api/v1/api-keys").header("Authorization", bearer(tokenA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("name", "Reporting", "scopes", List.of("payments:read")))), 201)
                .path("data").path("secret").asText();
        assertThat(readOnlyKey).startsWith("pf_test_");
        assertThat(call(get("/api/v1/payments/" + paymentId).header("Authorization", bearer(readOnlyKey)), 200)
                .path("data").path("id").asText()).isEqualTo(paymentId);
        call(post("/api/v1/payments").header("Authorization", bearer(readOnlyKey))
                .header("Idempotency-Key", "order-tenant-2").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("amount", 100, "currency", "USD"))), 403);
        call(get("/api/v1/connectors").header("X-API-Key", readOnlyKey), 403);
    }

    @Test
    void paymentsNeedAnIdempotencyKeyAndAnEligibleConnector() throws Exception {
        String token = register();
        call(post("/api/v1/payments").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("amount", 100, "currency", "USD"))), 400);

        JsonNode error = call(post("/api/v1/payments").header("Authorization", bearer(token))
                .header("Idempotency-Key", "no-connector-1").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("amount", 100, "currency", "USD"))), 422);
        assertThat(error.toString()).contains("NO_ELIGIBLE_CONNECTOR");
    }

    // ------------------------------------------------------------------------------------------------------------

    @Test
    void gatewayKeysCannotBeReplacedWithoutTheCurrentPassword() throws Exception {
        String token = register();
        String attackerKeys = Json.write(Map.of("secretKey", "sk_test_" + "attacker".repeat(4),
                "webhookSecret", "whsec_" + "attacker".repeat(4)));
        // A stolen session alone: no password
        JsonNode missing = call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"credentials\":" + attackerKeys + "}"), 422);
        assertThat(missing.path("error").path("code").asText()).isEqualTo("PASSWORD_CONFIRMATION_REQUIRED");
        // A guessed password
        JsonNode wrong = call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"guess-1234\",\"credentials\":" + attackerKeys + "}"), 422);
        assertThat(wrong.path("error").path("code").asText()).isEqualTo("PASSWORD_CONFIRMATION_FAILED");
        // Nothing was stored
        JsonNode connector = call(get("/api/v1/connectors/stripe").header("Authorization", bearer(token)), 200)
                .path("data");
        assertThat(connector.path("configured").asBoolean()).isFalse();
        // Non-credential changes need no password
        call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"priority\":5}"), 200);
    }

    @Test
    void twoFactorProtectsSignInAndGatewayKeys() throws Exception {
        String email = "mfa-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.test";
        String token = call(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("businessName", "MFA Store", "fullName", "Asha Rao", "email", email,
                        "password", PASSWORD, "countryCode", "IN"))), 201).path("data").path("token").asText();

        // Setup needs the password; the code from the app turns it on and returns recovery codes
        call(post("/api/v1/auth/mfa/setup").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"wrong-password-1\"}"), 422);
        String secret = call(post("/api/v1/auth/mfa/setup").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(Json.write(Map.of("password", PASSWORD))), 200)
                .path("data").path("secret").asText();
        call(post("/api/v1/auth/mfa/enable").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"000000\"}"), 422);
        JsonNode codes = call(post("/api/v1/auth/mfa/enable").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("code", com.payflow.identity.service.Totp.codeAt(secret, Instant.now().getEpochSecond())))), 200)
                .path("data").path("recoveryCodes");
        assertThat(codes.size()).isEqualTo(10);
        JsonNode me = call(get("/api/v1/auth/me").header("Authorization", bearer(token)), 200).path("data");
        assertThat(me.path("user").path("mfaEnabled").asBoolean()).isTrue();

        // Sign-in: the password alone is not enough; wrong codes fail; a recovery code works once
        JsonNode noCode = call(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("email", email, "password", PASSWORD))), 401);
        assertThat(noCode.path("error").path("code").asText()).isEqualTo("MFA_REQUIRED");
        JsonNode badCode = call(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("email", email, "password", PASSWORD, "otp", "123456"))), 401);
        assertThat(badCode.path("error").path("code").asText()).isEqualTo("MFA_INVALID");
        String recovery = codes.get(0).asText();
        call(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("email", email, "password", PASSWORD, "otp", recovery))), 200);
        call(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("email", email, "password", PASSWORD, "otp", recovery))), 401);

        // Gateway keys: password alone is refused once two-factor is on
        JsonNode keys = call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("currentPassword", PASSWORD, "credentials",
                        Map.of("secretKey", STRIPE_KEY, "webhookSecret", STRIPE_WEBHOOK_SECRET)))), 422);
        assertThat(keys.path("error").path("code").asText()).isEqualTo("MFA_CODE_REQUIRED");
        call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("currentPassword", PASSWORD, "otp", codes.get(1).asText(), "credentials",
                        Map.of("secretKey", STRIPE_KEY, "webhookSecret", STRIPE_WEBHOOK_SECRET)))), 200);

        // Removing keys needs the same confirmation
        call(delete("/api/v1/connectors/stripe/credentials").header("Authorization", bearer(token)), 422);
        call(delete("/api/v1/connectors/stripe/credentials").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("currentPassword", PASSWORD, "otp", codes.get(2).asText()))), 200);

        // A made-up verification token is refused
        call(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("token", "x".repeat(43)))), 400);
    }

    private String register() throws Exception {
        int n = merchants.incrementAndGet();
        JsonNode auth = call(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("businessName", "Acme Store " + n, "fullName", "Priya Shah",
                        "email", "owner" + n + "@acme-" + UUID.randomUUID().toString().substring(0, 8) + ".test",
                        "password", PASSWORD, "countryCode", "IN"))), 201);
        String token = auth.path("data").path("token").asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private String configureStripe(String token) throws Exception {
        JsonNode connector = call(put("/api/v1/connectors/stripe").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("enabled", true, "currentPassword", PASSWORD, "credentials",
                        Map.of("secretKey", STRIPE_KEY, "webhookSecret", STRIPE_WEBHOOK_SECRET)))), 200).path("data");
        assertThat(connector.path("usable").asBoolean()).isTrue();
        assertThat(connector.path("credentialSource").asText()).isEqualTo("MERCHANT");
        assertThat(connector.toString()).doesNotContain(STRIPE_KEY).doesNotContain(STRIPE_WEBHOOK_SECRET);
        return connector.path("id").asText();
    }

    private JsonNode createPayment(String token, long amount, String key) throws Exception {
        return call(post("/api/v1/payments").header("Authorization", bearer(token)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(Json.write(Map.of("amount", amount, "currency", "USD", "orderId", key,
                        "customer", Map.of("email", "buyer@example.com")))), 201).path("data");
    }

    private JsonNode getPayment(String token, String paymentId) throws Exception {
        return call(get("/api/v1/payments/" + paymentId).header("Authorization", bearer(token)), 200).path("data");
    }

    private void sendStripeWebhook(String connectorId, String body) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        String signature = Hashing.hmacSha256Hex(STRIPE_WEBHOOK_SECRET, timestamp + "." + body);
        call(post("/api/v1/webhooks/stripe/" + connectorId).contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", "t=" + timestamp + ",v1=" + signature).content(body), 200);
    }

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as("HTTP status, body: %s", body).isEqualTo(expectedStatus);
        return body.isBlank() ? Json.object() : Json.tree(body);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String sessionEvent(String eventId, String type, String sessionId, String attemptId, long amount) {
        return """
                {"id":"%s","type":"%s","data":{"object":{"id":"%s","object":"checkout.session","status":"complete",
                 "payment_status":"paid","amount_total":%d,"currency":"usd","payment_intent":"pi_%s",
                 "metadata":{"fluxpay_attempt_id":"%s"}}}}
                """.formatted(eventId, type, sessionId, amount, sessionId, attemptId);
    }

    private static String refundEvent(String eventId, String stripeRefundId, String refundId) {
        return """
                {"id":"%s","type":"refund.updated","data":{"object":{"id":"%s","object":"refund","status":"succeeded",
                 "amount":10000,"metadata":{"fluxpay_refund_id":"%s"}}}}
                """.formatted(eventId, stripeRefundId, refundId);
    }

    /** Minimal stand-in for the Stripe API: Checkout Sessions and Refunds, with state the test can change. */
    static final class StripeStub extends Dispatcher {

        private static final Pattern FIELD = Pattern.compile("(?:^|&)([^=&]+)=([^&]*)");

        private record Session(long amount, String currency, String attemptId) {
        }

        private final Map<String, Session> sessions = new ConcurrentHashMap<>();
        private final Set<String> paid = ConcurrentHashMap.newKeySet();
        private final Map<String, String> refundsByFluxpayId = new ConcurrentHashMap<>();
        private final Set<String> refunded = ConcurrentHashMap.newKeySet();
        private final AtomicInteger ids = new AtomicInteger();

        int sessionCount() {
            return sessions.size();
        }

        String sessionForAttempt(String attemptId) {
            return sessions.entrySet().stream().filter(e -> e.getValue().attemptId().equals(attemptId))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
        }

        String refundFor(String fluxpayRefundId) {
            return refundsByFluxpayId.get(fluxpayRefundId);
        }

        void markPaid(String sessionId) {
            paid.add(sessionId);
        }

        void markRefunded(String stripeRefundId) {
            refunded.add(stripeRefundId);
        }

        @Override
        public MockResponse dispatch(RecordedRequest request) {
            String path = request.getPath() == null ? "" : request.getPath();
            if (!("Bearer " + STRIPE_KEY).equals(request.getHeader("Authorization"))) {
                return json(401, "{\"error\":{\"message\":\"Invalid API Key provided\"}}");
            }
            if ("POST".equals(request.getMethod()) && path.equals("/v1/checkout/sessions")) {
                Map<String, String> form = form(request.getBody().readUtf8());
                String id = "cs_test_" + ids.incrementAndGet();
                sessions.put(id, new Session(Long.parseLong(form.get("line_items[0][price_data][unit_amount]")),
                        form.get("line_items[0][price_data][currency]"), form.get("metadata[fluxpay_attempt_id]")));
                return json(200, "{\"id\":\"" + id + "\",\"url\":\"https://checkout.stripe.com/c/pay/" + id
                        + "\",\"status\":\"open\"}");
            }
            if ("POST".equals(request.getMethod()) && path.startsWith("/v1/checkout/sessions/") && path.endsWith("/expire")) {
                return json(200, "{\"status\":\"expired\"}");
            }
            if ("GET".equals(request.getMethod()) && path.startsWith("/v1/checkout/sessions/")) {
                String id = path.substring("/v1/checkout/sessions/".length()).split("\\?")[0];
                Session session = sessions.get(id);
                if (session == null) {
                    return json(404, "{\"error\":{\"message\":\"No such checkout session\"}}");
                }
                return paid.contains(id)
                        ? json(200, "{\"id\":\"" + id + "\",\"status\":\"complete\",\"payment_status\":\"paid\",\"amount_total\":"
                        + session.amount() + ",\"currency\":\"" + session.currency() + "\",\"payment_intent\":{\"id\":\"pi_"
                        + id + "\",\"payment_method\":{\"type\":\"card\"}}}")
                        : json(200, "{\"id\":\"" + id + "\",\"status\":\"open\",\"payment_status\":\"unpaid\",\"amount_total\":"
                        + session.amount() + ",\"currency\":\"" + session.currency() + "\",\"payment_intent\":null}");
            }
            if ("POST".equals(request.getMethod()) && path.equals("/v1/refunds")) {
                Map<String, String> form = form(request.getBody().readUtf8());
                String id = "re_test_" + ids.incrementAndGet();
                refundsByFluxpayId.put(form.get("metadata[fluxpay_refund_id]"), id);
                return json(200, "{\"id\":\"" + id + "\",\"status\":\"pending\",\"amount\":" + form.get("amount") + "}");
            }
            if ("GET".equals(request.getMethod()) && path.startsWith("/v1/refunds/")) {
                String id = path.substring("/v1/refunds/".length());
                return json(200, "{\"id\":\"" + id + "\",\"status\":\"" + (refunded.contains(id) ? "succeeded" : "pending") + "\"}");
            }
            return json(404, "{\"error\":{\"message\":\"Unrecognized request URL\"}}");
        }

        private static Map<String, String> form(String body) {
            Map<String, String> fields = new ConcurrentHashMap<>();
            Matcher matcher = FIELD.matcher(body);
            while (matcher.find()) {
                fields.put(URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8),
                        URLDecoder.decode(matcher.group(2), StandardCharsets.UTF_8));
            }
            return fields;
        }

        private static MockResponse json(int status, String body) {
            return new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body);
        }
    }
}
