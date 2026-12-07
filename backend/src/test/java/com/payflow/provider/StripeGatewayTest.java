package com.payflow.provider;

import com.payflow.common.config.PayflowProperties;
import com.payflow.common.crypto.Hashing;
import com.payflow.provider.adapter.stripe.StripeGateway;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.http.GatewayHttpClient;
import com.payflow.provider.spi.AttemptRef;
import com.payflow.provider.spi.CreatePaymentCommand;
import com.payflow.provider.spi.CreateResult;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.CustomerInfo;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.GatewayErrorKind;
import com.payflow.provider.spi.GatewayException;
import com.payflow.provider.spi.GatewayPaymentStatus;
import com.payflow.provider.spi.GatewayRefundStatus;
import com.payflow.provider.spi.NextActionType;
import com.payflow.provider.spi.RefundCommand;
import com.payflow.provider.spi.RefundResult;
import com.payflow.provider.spi.StatusResult;
import com.payflow.provider.spi.WebhookEventData;
import com.payflow.provider.spi.WebhookRequest;
import com.payflow.provider.spi.WebhookSignatureException;
import io.micrometer.core.instrument.MeterRegistry;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StripeGatewayTest {

    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private static final String SECRET_KEY = "sk_" + "test_" + "51UnitTestKeyForMockServer";
    private static final String WEBHOOK_SECRET = "wh" + "sec_" + "unitTestStripeSigningSecret";

    private MockWebServer server;
    private StripeGateway gateway;
    private GatewayContext context;
    private final UUID paymentId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        PayflowProperties properties = new PayflowProperties();
        properties.getProviders().getStripe().setBaseUrl(server.url("/").toString());
        GatewayHttpClient http = new GatewayHttpClient(properties,
                new DefaultListableBeanFactory().getBeanProvider(MeterRegistry.class));
        gateway = new StripeGateway(http, properties, Clock.fixed(NOW, ZoneOffset.UTC));
        context = new GatewayContext(UUID.randomUUID(), UUID.randomUUID(), GatewayCode.STRIPE, ConnectorMode.TEST,
                Map.of("secretKey", SECRET_KEY, "webhookSecret", WEBHOOK_SECRET), CredentialSource.MERCHANT);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    private static MockResponse json(int status, String body) {
        return new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body);
    }

    @Test
    void createsACheckoutSessionWithIdempotencyKeyAmountAndMetadata() throws Exception {
        server.enqueue(json(200, """
                {"id":"cs_test_a1","url":"https://checkout.stripe.com/c/pay/cs_test_a1","status":"open"}
                """));
        CreatePaymentCommand command = new CreatePaymentCommand(paymentId, attemptId, 1, "ORD-1001", 49_900, "USD",
                "Annual plan", "CARD", new CustomerInfo("cus_1", "Asha Rao", "asha@example.com", null), "Acme",
                "https://api.fluxpay.test/return", "https://api.fluxpay.test/return?cancelled=true", null,
                NOW.plus(2, ChronoUnit.HOURS), Map.of());

        CreateResult result = gateway.createPayment(context, command);

        assertThat(result.providerReference()).isEqualTo("cs_test_a1");
        assertThat(result.nextAction().type()).isEqualTo(NextActionType.REDIRECT);
        assertThat(result.nextAction().url()).isEqualTo("https://checkout.stripe.com/c/pay/cs_test_a1");

        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/v1/checkout/sessions");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + SECRET_KEY);
        assertThat(request.getHeader("Idempotency-Key")).isEqualTo("fp-" + attemptId);
        String form = URLDecoder.decode(request.getBody().readUtf8(), StandardCharsets.UTF_8);
        assertThat(form).contains("line_items[0][price_data][unit_amount]=49900")
                .contains("line_items[0][price_data][currency]=usd")
                .contains("metadata[fluxpay_attempt_id]=" + attemptId)
                .contains("payment_intent_data[metadata][fluxpay_payment_id]=" + paymentId)
                .contains("customer_email=asha@example.com")
                .contains("payment_method_types[0]=card")
                .contains("expires_at=" + NOW.plus(2, ChronoUnit.HOURS).getEpochSecond());
    }

    @Test
    void paidSessionMapsToSucceededWithTransactionDetails() throws Exception {
        server.enqueue(json(200, """
                {"id":"cs_test_a1","status":"complete","payment_status":"paid","amount_total":49900,"currency":"usd",
                 "payment_intent":{"id":"pi_123","payment_method":{"type":"card"}}}
                """));

        StatusResult status = gateway.fetchStatus(context,
                new AttemptRef(paymentId, attemptId, "cs_test_a1", null, 49_900, "USD"));

        assertThat(status.status()).isEqualTo(GatewayPaymentStatus.SUCCEEDED);
        assertThat(status.providerTransactionId()).isEqualTo("pi_123");
        assertThat(status.amountMinor()).isEqualTo(49_900L);
        assertThat(status.currency()).isEqualTo("USD");
        assertThat(status.paymentMethod()).isEqualTo("CARD");
        assertThat(server.takeRequest().getPath()).startsWith("/v1/checkout/sessions/cs_test_a1?expand");
    }

    @Test
    void openSessionWithADeclineStaysPendingAndCarriesTheDeclineReason() {
        server.enqueue(json(200, """
                {"id":"cs_test_a1","status":"open","payment_status":"unpaid","amount_total":49900,"currency":"usd",
                 "payment_intent":{"id":"pi_123","last_payment_error":{"code":"card_declined",
                   "decline_code":"insufficient_funds","message":"Your card has insufficient funds."}}}
                """));

        StatusResult status = gateway.fetchStatus(context,
                new AttemptRef(paymentId, attemptId, "cs_test_a1", null, 49_900, "USD"));

        assertThat(status.status()).isEqualTo(GatewayPaymentStatus.PENDING);
        assertThat(status.failureCode()).isEqualTo("insufficient_funds");
        assertThat(status.failureMessage()).contains("insufficient funds");
    }

    @Test
    void gatewayErrorsAreClassifiedForFailover() {
        server.enqueue(json(401, "{\"error\":{\"message\":\"Invalid API Key provided\",\"type\":\"invalid_request_error\"}}"));
        server.enqueue(json(503, "{\"error\":{\"message\":\"Service unavailable\"}}"));
        AttemptRef ref = new AttemptRef(paymentId, attemptId, "cs_test_a1", null, 100, "USD");

        assertThatThrownBy(() -> gateway.fetchStatus(context, ref))
                .isInstanceOfSatisfying(GatewayException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GatewayErrorKind.AUTHENTICATION);
                    assertThat(e.getMessage()).doesNotContain(SECRET_KEY);
                });
        assertThatThrownBy(() -> gateway.fetchStatus(context, ref))
                .isInstanceOfSatisfying(GatewayException.class,
                        e -> assertThat(e.kind()).isEqualTo(GatewayErrorKind.SERVER_ERROR));
    }

    @Test
    void refundsTheCapturedPaymentIntentIdempotently() throws Exception {
        server.enqueue(json(200, "{\"id\":\"re_1\",\"status\":\"pending\",\"amount\":1000}"));
        UUID refundId = UUID.randomUUID();

        RefundResult result = gateway.refund(context, new RefundCommand(refundId, paymentId, attemptId, "cs_test_a1",
                "pi_123", null, 1_000, "USD", "requested_by_customer"));

        assertThat(result.status()).isEqualTo(GatewayRefundStatus.PENDING);
        assertThat(result.providerRefundReference()).isEqualTo("re_1");
        RecordedRequest request = server.takeRequest();
        assertThat(request.getPath()).isEqualTo("/v1/refunds");
        assertThat(request.getHeader("Idempotency-Key")).isEqualTo("fp-refund-" + refundId);
        String form = URLDecoder.decode(request.getBody().readUtf8(), StandardCharsets.UTF_8);
        assertThat(form).contains("payment_intent=pi_123").contains("amount=1000")
                .contains("reason=requested_by_customer").contains("metadata[fluxpay_refund_id]=" + refundId);
    }

    @Test
    void verifiedWebhookIsNormalizedToThePaymentAttempt() {
        String body = """
                {"id":"evt_1","type":"checkout.session.completed","data":{"object":{"id":"cs_test_a1",
                 "status":"complete","payment_status":"paid","amount_total":49900,"currency":"usd",
                 "payment_intent":"pi_123","metadata":{"fluxpay_attempt_id":"%s"}}}}
                """.formatted(attemptId);

        List<WebhookEventData> events = gateway.parseWebhook(context, signed(body, NOW.getEpochSecond()));

        assertThat(events).hasSize(1);
        WebhookEventData event = events.get(0);
        assertThat(event.kind()).isEqualTo(WebhookEventData.Kind.PAYMENT);
        assertThat(event.providerEventId()).isEqualTo("evt_1");
        assertThat(event.attemptId()).isEqualTo(attemptId);
        assertThat(event.providerReference()).isEqualTo("cs_test_a1");
        assertThat(event.paymentStatus().status()).isEqualTo(GatewayPaymentStatus.SUCCEEDED);
        assertThat(event.paymentStatus().providerTransactionId()).isEqualTo("pi_123");
    }

    @Test
    void tamperedStaleOrUnsignedWebhooksAreRejected() {
        String body = "{\"id\":\"evt_1\",\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_1\"}}}";
        WebhookRequest valid = signed(body, NOW.getEpochSecond());

        WebhookRequest tampered = new WebhookRequest(valid.headers(), body.replace("cs_1", "cs_2"), Map.of(),
                "application/json");
        assertThatThrownBy(() -> gateway.parseWebhook(context, tampered)).isInstanceOf(WebhookSignatureException.class);
        assertThatThrownBy(() -> gateway.parseWebhook(context, signed(body, NOW.getEpochSecond() - 600)))
                .isInstanceOf(WebhookSignatureException.class);
        assertThatThrownBy(() -> gateway.parseWebhook(context,
                new WebhookRequest(Map.of(), body, Map.of(), "application/json")))
                .isInstanceOf(WebhookSignatureException.class);
    }

    private static WebhookRequest signed(String body, long timestamp) {
        String signature = Hashing.hmacSha256Hex(WEBHOOK_SECRET, timestamp + "." + body);
        return new WebhookRequest(Map.of("stripe-signature", "t=" + timestamp + ",v1=" + signature), body, Map.of(),
                "application/json");
    }
}
