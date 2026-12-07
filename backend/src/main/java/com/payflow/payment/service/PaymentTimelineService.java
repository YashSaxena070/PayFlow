package com.payflow.payment.service;

import com.payflow.common.error.PayflowException;
import com.payflow.common.money.Money;
import com.payflow.outbox.repository.OutboxEventRepository;
import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentAttempt;
import com.payflow.payment.dto.TimelineEntry;
import com.payflow.payment.repository.PaymentAttemptRepository;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.provider.service.ProviderCatalog;
import com.payflow.reconciliation.repository.ReconciliationCaseRepository;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.webhook.repository.WebhookEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** A payment's history from every source, oldest first. */
@Service
public class PaymentTimelineService {

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final WebhookEventRepository gatewayEvents;
    private final OutboxEventRepository outbox;
    private final ReconciliationCaseRepository cases;
    private final ProviderCatalog catalog;

    public PaymentTimelineService(PaymentRepository payments, PaymentAttemptRepository attempts, RefundRepository refunds,
                                  WebhookEventRepository gatewayEvents, OutboxEventRepository outbox,
                                  ReconciliationCaseRepository cases, ProviderCatalog catalog) {
        this.payments = payments;
        this.attempts = attempts;
        this.refunds = refunds;
        this.gatewayEvents = gatewayEvents;
        this.outbox = outbox;
        this.cases = cases;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public List<TimelineEntry> timeline(UUID merchantId, UUID paymentId) {
        Payment payment = payments.findByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> PayflowException.notFound("Payment"));
        List<TimelineEntry> entries = new ArrayList<>();
        entries.add(new TimelineEntry(payment.getCreatedAt(), "payment", "Payment created",
                Money.toMajorString(payment.getAmountMinor(), payment.getCurrency()) + " " + payment.getCurrency()
                        + " for order " + payment.getOrderId(), "CREATED", null));
        for (PaymentAttempt a : attempts.findByPaymentIdOrderByAttemptNumberAsc(paymentId)) {
            String connector = catalog.codeOf(a.getProviderId()).code();
            entries.add(new TimelineEntry(a.getSubmittedAt(), "attempt",
                    "Attempt #" + a.getAttemptNumber() + " sent to " + connector,
                    a.getLatencyMs() == null ? null : "Gateway answered in " + a.getLatencyMs() + " ms",
                    a.getStatus().name(), a.getProviderReference()));
            if (a.getCompletedAt() != null) {
                String detail = a.getFailureMessage() != null ? a.getFailureMessage()
                        : a.getProviderTransactionId() != null ? "Gateway transaction " + a.getProviderTransactionId() : null;
                entries.add(new TimelineEntry(a.getCompletedAt(), "attempt",
                        "Attempt #" + a.getAttemptNumber() + " " + a.getStatus().name().toLowerCase(Locale.ROOT)
                                .replace('_', ' '), detail, a.getStatus().name(), a.getProviderTransactionId()));
            }
        }
        gatewayEvents.findByPaymentIdOrderByReceivedAtAsc(paymentId).forEach(e -> entries.add(new TimelineEntry(
                e.getReceivedAt(), "gateway_event", "Notification from " + catalog.codeOf(e.getProviderId()).code(),
                e.getEventType() + (e.getErrorMessage() != null ? " — " + e.getErrorMessage() : ""),
                e.getProcessingStatus(), e.getProviderEventId())));
        outbox.findByAggregateIdOrderByOccurredAtAsc(paymentId).forEach(e -> entries.add(new TimelineEntry(
                e.getOccurredAt(), "event", "Event " + e.getEventType(),
                e.getPublishedAt() == null ? "Queued for delivery" : "Published", null, e.getId().toString())));
        refunds.findByPaymentIdOrderByCreatedAtAsc(paymentId).forEach(r -> {
            String amount = Money.toMajorString(r.getAmountMinor(), r.getCurrency()) + " " + r.getCurrency();
            entries.add(new TimelineEntry(r.getCreatedAt(), "refund", "Refund of " + amount + " requested",
                    r.getReason(), "PENDING", r.getId().toString()));
            if (r.getCompletedAt() != null) {
                entries.add(new TimelineEntry(r.getCompletedAt(), "refund",
                        "Refund " + r.getStatus().name().toLowerCase(Locale.ROOT), r.getFailureMessage(),
                        r.getStatus().name(), r.getProviderRefundReference()));
            }
        });
        cases.findByPaymentIdOrderByCreatedAtDesc(paymentId).forEach(c -> {
            entries.add(new TimelineEntry(c.getCreatedAt(), "case", "Reconciliation case: " + c.getCaseType().label(),
                    c.getDetails(), "OPEN", c.getId().toString()));
            if (c.getResolvedAt() != null) {
                entries.add(new TimelineEntry(c.getResolvedAt(), "case", "Case resolved: "
                        + c.getResolution().name().toLowerCase(Locale.ROOT).replace('_', ' '),
                        c.getResolutionReason(), "RESOLVED", c.getId().toString()));
            }
        });
        entries.sort(Comparator.comparing(TimelineEntry::at));
        return entries;
    }
}
