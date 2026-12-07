package com.payflow.payment.service;

import com.payflow.common.json.Json;
import com.payflow.payment.domain.AttemptStatus;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.domain.PaymentStatus;
import com.payflow.payment.dto.AttemptResponse;
import com.payflow.payment.dto.PaymentResponse;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.provider.spi.NextAction;
import com.payflow.routing.engine.RoutingDecision;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/** Maps payments to API and event representations. */
@Component
public class PaymentViews {

    private final ProviderCatalog catalog;
    private final CheckoutTokens tokens;

    public PaymentViews(ProviderCatalog catalog, CheckoutTokens tokens) {
        this.catalog = catalog;
        this.tokens = tokens;
    }

    /** Full API view: attempts, routing explanation, next action and checkout link. */
    public PaymentResponse detail(Payment p, List<PaymentAttempt> attempts, String clientSecret) {
        return build(p, attempts, true, clientSecret, true);
    }

    /** List view: no attempts or routing details. */
    public PaymentResponse summary(Payment p) {
        return build(p, List.of(), false, null, false);
    }

    /** Payload of webhook events: no secrets or checkout link. */
    public PaymentResponse event(Payment p, List<PaymentAttempt> attempts) {
        return build(p, attempts, false, null, false);
    }

    public AttemptResponse attempt(PaymentAttempt a) {
        return new AttemptResponse(a.getId(), a.getAttemptNumber(), catalog.codeOf(a.getProviderId()).code(),
                a.getStatus().name(), a.getProviderReference(), a.getProviderTransactionId(), a.getPaymentMethod(),
                a.getMode() == null ? null : a.getMode().name(),
                a.getCredentialSource() == null ? null : a.getCredentialSource().name(), a.getRawStatus(),
                a.getFailureCode(), a.getFailureMessage(), a.getLatencyMs(), a.getSubmittedAt(), a.getCompletedAt());
    }

    public static NextAction currentAction(Payment p, List<PaymentAttempt> attempts) {
        if (p.getStatus() != PaymentStatus.REQUIRES_ACTION) {
            return null;
        }
        return attempts.stream()
                .filter(a -> a.getStatus() == AttemptStatus.REQUIRES_ACTION)
                .max(Comparator.comparingInt(PaymentAttempt::getAttemptNumber))
                .map(PaymentAttempt::nextAction)
                .orElse(null);
    }

    private PaymentResponse build(Payment p, List<PaymentAttempt> attempts, boolean withAttempts, String clientSecret,
                                  boolean withCheckout) {
        RoutingDecision.Explanation routing = null;
        if (withAttempts && p.getRoutingExplanation() != null) {
            try {
                routing = Json.read(p.getRoutingExplanation(), RoutingDecision.Explanation.class);
            } catch (IllegalArgumentException e) {
                routing = null;
            }
        }
        List<AttemptResponse> attemptViews = withAttempts ? attempts.stream()
                .sorted(Comparator.comparingInt(PaymentAttempt::getAttemptNumber)).map(this::attempt).toList() : null;
        String checkoutUrl = withCheckout && p.getStatus().isOpen() ? tokens.checkoutUrl(p) : null;
        return new PaymentResponse(p.getId(), p.getStatus().name(), p.getAmountMinor(), p.getAmountRefundedMinor(),
                p.refundableAmount(), p.getCurrency(), p.getOrderId(), p.getDescription(), p.getPaymentMethod(),
                p.customer(), p.metadata().isEmpty() ? null : p.metadata(), p.getConnectorCode(),
                p.getMode() == null ? null : p.getMode().name(), p.getAttemptCount(), p.getFailureCode(),
                p.getFailureMessage(), checkoutUrl, clientSecret, withAttempts ? currentAction(p, attempts) : null,
                p.getReturnUrl(), routing, attemptViews, p.getExpiresAt(), p.getSucceededAt(), p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
