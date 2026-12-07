package com.payflow.webhook.service;

import com.payflow.common.dto.PageResponse;
import com.payflow.common.error.ErrorCode;
import com.payflow.common.error.PayflowException;
import com.payflow.common.json.Json;
import com.payflow.common.web.Pages;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.service.PaymentSyncService;
import com.payflow.provider.domain.GatewayCode;
import com.payflow.provider.domain.Provider;
import com.payflow.provider.service.ConnectorService;
import com.payflow.provider.service.GatewayRegistry;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.provider.service.ResolvedConnector;
import com.payflow.provider.spi.CredentialSource;
import com.payflow.provider.spi.GatewayContext;
import com.payflow.provider.spi.PaymentGateway;
import com.payflow.provider.spi.WebhookEventData;
import com.payflow.provider.spi.WebhookRequest;
import com.payflow.provider.spi.WebhookSignatureException;
import com.payflow.refund.domain.Refund;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.refund.service.RefundService;
import com.payflow.webhook.domain.WebhookEvent;
import com.payflow.webhook.dto.WebhookEventResponse;
import com.payflow.webhook.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Receives gateway notifications. A notification is verified with the credentials of the account it was sent
 * for (the merchant connector in the URL, or the platform account), stored once per gateway event id, and
 * applied only to attempts made with those same credentials, so one merchant's gateway account can never
 * change another merchant's payments.
 */
@Service
public class InboundWebhookService {

    private static final Logger log = LoggerFactory.getLogger(InboundWebhookService.class);

    private final ConnectorService connectors;
    private final GatewayRegistry registry;
    private final ProviderCatalog catalog;
    private final WebhookEventRepository events;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final PaymentSyncService sync;
    private final RefundService refundService;
    private final TransactionTemplate tx;
    private final Clock clock;

    public InboundWebhookService(ConnectorService connectors, GatewayRegistry registry, ProviderCatalog catalog,
                                 WebhookEventRepository events, PaymentRepository payments,
                                 PaymentAttemptRepository attempts, RefundRepository refunds, PaymentSyncService sync,
                                 RefundService refundService, PlatformTransactionManager transactionManager,
                                 Clock clock) {
        this.connectors = connectors;
        this.registry = registry;
        this.catalog = catalog;
        this.events = events;
        this.payments = payments;
        this.attempts = attempts;
        this.refunds = refunds;
        this.sync = sync;
        this.refundService = refundService;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Verifies, stores and applies a notification. Returns the body the gateway expects as acknowledgement. */
    public String receive(String provider, UUID connectorId, WebhookRequest request, String remoteIp) {
        GatewayCode code = GatewayCode.find(provider).orElseThrow(() -> PayflowException.notFound("Gateway"));
        PaymentGateway adapter = registry.get(code);
        GatewayContext context = context(code, connectorId);
        List<WebhookEventData> parsed;
        try {
            parsed = adapter.parseWebhook(context, request);
        } catch (WebhookSignatureException e) {
            log.warn("Rejected {} webhook for connector {} from {}: {}", code.code(), connectorId, remoteIp, e.getMessage());
            throw new PayflowException(ErrorCode.WEBHOOK_SIGNATURE_INVALID, HttpStatus.UNAUTHORIZED,
                    "Webhook signature verification failed");
        }
        Provider providerRow = catalog.provider(code);
        String payload = PayloadRedactor.redact(request.body(), request.formParams());
        for (WebhookEventData data : parsed) {
            Optional<WebhookEvent> stored = store(providerRow.getId(), data, payload, context);
            stored.ifPresent(event -> process(event.getId(), data, context));
        }
        return adapter.webhookAck();
    }

    /** Processes a stored notification again (for example after fixing a connector), without re-verifying it. */
    public WebhookEventResponse replay(UUID merchantId, UUID eventId) {
        WebhookEvent event = events.findByIdAndMerchantId(eventId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Webhook event"));
        if (event.getNormalizedJson() == null) {
            throw PayflowException.validation("This event has nothing to replay");
        }
        WebhookEventData data = Json.read(event.getNormalizedJson(), WebhookEventData.class);
        GatewayCode code = catalog.codeOf(event.getProviderId());
        GatewayContext context = context(code, event.getConnectorId());
        process(event.getId(), data, context);
        return view(events.findById(eventId).orElseThrow(), true);
    }

    @Transactional(readOnly = true)
    public PageResponse<WebhookEventResponse> list(UUID merchantId, String connector, String status, UUID paymentId,
                                                   Integer page, Integer size) {
        UUID providerId = connector == null || connector.isBlank() ? null
                : catalog.provider(GatewayCode.find(connector)
                .orElseThrow(() -> PayflowException.validation("Unknown connector '" + connector + "'"))).getId();
        String normalizedStatus = status == null || status.isBlank() ? null : status.strip().toUpperCase();
        return PageResponse.of(events.search(merchantId, providerId, normalizedStatus, paymentId,
                Pages.of(page, size, org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "receivedAt"))), e -> view(e, false));
    }

    @Transactional(readOnly = true)
    public WebhookEventResponse get(UUID merchantId, UUID eventId) {
        return view(events.findByIdAndMerchantId(eventId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Webhook event")), true);
    }

    // ------------------------------------------------------------------------------------------------------------

    private GatewayContext context(GatewayCode code, UUID connectorId) {
        if (connectorId != null) {
            ResolvedConnector connector = connectors.webhookConnector(code, connectorId)
                    .orElseThrow(() -> PayflowException.notFound("Connector"));
            if (connector.source() == CredentialSource.NONE || connector.credentials().isEmpty()) {
                throw new PayflowException(ErrorCode.CONNECTOR_NOT_CONFIGURED, HttpStatus.NOT_FOUND,
                        "This connector has no credentials to verify notifications with");
            }
            return connector.context();
        }
        return connectors.platformContext(code).orElseThrow(() -> new PayflowException(ErrorCode.RESOURCE_NOT_FOUND,
                HttpStatus.NOT_FOUND, "No platform " + code.code() + " account is configured on this deployment"));
    }

    /** Stores the event; empty when it was already processed (gateways deliver at least once). */
    private Optional<WebhookEvent> store(UUID providerId, WebhookEventData data, String payload, GatewayContext context) {
        String eventId = data.providerEventId() != null ? data.providerEventId()
                : data.eventType() + ":" + Objects.requireNonNullElse(data.providerReference(),
                Objects.requireNonNullElse(data.providerRefundReference(), UUID.randomUUID().toString()));
        try {
            return tx.execute(status -> {
                Optional<WebhookEvent> existing = events.findByProviderIdAndProviderEventId(providerId, eventId);
                if (existing.isPresent()) {
                    WebhookEvent event = existing.get();
                    // Retry events that could not be matched before (e.g. a notification racing the API response).
                    return WebhookEvent.FAILED.equals(event.getProcessingStatus()) ? existing : Optional.<WebhookEvent>empty();
                }
                WebhookEvent event = new WebhookEvent(providerId, eventId, data.eventType(), payload, Json.write(data),
                        context.merchantId(), context.connectorId(), clock.instant());
                events.saveAndFlush(event);
                return Optional.of(event);
            });
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();
        }
    }

    private void process(UUID eventId, WebhookEventData data, GatewayContext context) {
        try {
            switch (data.kind()) {
                case PAYMENT -> processPayment(eventId, data, context);
                case REFUND -> processRefund(eventId, data, context);
                case IGNORED -> finish(eventId, WebhookEvent.IGNORED, null, null, null, null, null);
            }
        } catch (RuntimeException e) {
            log.error("Processing webhook event {} failed", eventId, e);
            finish(eventId, WebhookEvent.FAILED, "Processing failed: " + e.getMessage(), null, null, null, null);
            throw e;
        }
    }

    private void processPayment(UUID eventId, WebhookEventData data, GatewayContext context) {
        Optional<PaymentAttempt> found = findAttempt(data, context);
        if (found.isEmpty()) {
            finish(eventId, WebhookEvent.FAILED, "No payment attempt matches this notification for this account",
                    null, null, null, null);
            return;
        }
        PaymentAttempt attempt = found.get();
        Payment payment = payments.findById(attempt.getPaymentId()).orElseThrow();
        if (data.paymentStatus() == null) {
            finish(eventId, WebhookEvent.IGNORED, null, payment.getMerchantId(), payment.getId(), attempt.getId(), null);
            return;
        }
        sync.apply(payment.getId(), attempt.getId(), data.paymentStatus(), "webhook");
        finish(eventId, WebhookEvent.PROCESSED, null, payment.getMerchantId(), payment.getId(), attempt.getId(), null);
    }

    private void processRefund(UUID eventId, WebhookEventData data, GatewayContext context) {
        GatewayCode code = context.gateway();
        Optional<Refund> found = Optional.empty();
        if (data.refundId() != null) {
            found = refunds.findById(data.refundId());
        }
        if (found.isEmpty() && data.providerRefundReference() != null) {
            found = refunds.findByProviderCodeAndProviderRefundReference(code.code(), data.providerRefundReference())
                    .stream().findFirst();
        }
        Optional<PaymentAttempt> attempt = found.flatMap(r -> r.getAttemptId() == null ? Optional.empty()
                : attempts.findById(r.getAttemptId())).filter(a -> belongsTo(a, context));
        if (found.isEmpty() || attempt.isEmpty() || data.refundStatus() == null) {
            finish(eventId, WebhookEvent.FAILED, "No refund matches this notification for this account",
                    null, null, null, null);
            return;
        }
        Refund refund = found.get();
        refundService.applyGatewayResult(refund.getId(), data.refundStatus(), "webhook");
        finish(eventId, WebhookEvent.PROCESSED, null, refund.getMerchantId(), refund.getPaymentId(),
                refund.getAttemptId(), refund.getId());
    }

    private Optional<PaymentAttempt> findAttempt(WebhookEventData data, GatewayContext context) {
        UUID providerId = catalog.provider(context.gateway()).getId();
        Optional<PaymentAttempt> attempt = Optional.empty();
        if (data.attemptId() != null) {
            attempt = attempts.findById(data.attemptId())
                    .filter(a -> data.providerReference() == null || a.getProviderReference() == null
                            || a.getProviderReference().equals(data.providerReference()));
        }
        if (attempt.isEmpty() && data.providerReference() != null) {
            attempt = attempts.findByProviderIdAndProviderReference(providerId, data.providerReference()).stream()
                    .filter(a -> belongsTo(a, context)).findFirst();
        }
        return attempt.filter(a -> a.getProviderId().equals(providerId)).filter(a -> belongsTo(a, context));
    }

    /** Tenant isolation: the attempt must have been made with the account that signed the notification. */
    private static boolean belongsTo(PaymentAttempt attempt, GatewayContext context) {
        if (context.source() == CredentialSource.PLATFORM) {
            return attempt.getCredentialSource() == CredentialSource.PLATFORM;
        }
        return attempt.getCredentialSource() == CredentialSource.MERCHANT
                && Objects.equals(attempt.getConnectorId(), context.connectorId());
    }

    private void finish(UUID eventId, String status, String error, UUID merchantId, UUID paymentId, UUID attemptId,
                        UUID refundId) {
        tx.executeWithoutResult(s -> events.findById(eventId).ifPresent(e ->
                e.finish(status, error, merchantId, paymentId, attemptId, refundId, clock.instant())));
    }

    private WebhookEventResponse view(WebhookEvent e, boolean withPayload) {
        return new WebhookEventResponse(e.getId(), catalog.codeOf(e.getProviderId()).code(), e.getProviderEventId(),
                e.getEventType(), e.getProcessingStatus(), e.getErrorMessage(), e.getPaymentId(), e.getAttemptId(),
                e.getRefundId(), withPayload ? e.getPayloadRedacted() : null, e.getReceivedAt(), e.getProcessedAt());
    }
}
