package com.payflow.payment.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.payflow.common.json.Json;
import com.payflow.common.persistence.AssignedIdEntity;
import com.payflow.provider.domain.ConnectorMode;
import com.payflow.provider.spi.CustomerInfo;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment extends AssignedIdEntity {

    private static final TypeReference<TreeMap<String, String>> METADATA = new TypeReference<>() {
    };

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "order_id", nullable = false, length = 100)
    private String orderId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "payment_method", length = 50)
    private String paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private PaymentStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 255)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(length = 500)
    private String description;

    @Column(name = "customer_id", length = 100)
    private String customerId;

    @Column(name = "customer_name", length = 150)
    private String customerName;

    @Column(name = "customer_email", length = 255)
    private String customerEmail;

    @Column(name = "customer_phone", length = 32)
    private String customerPhone;

    @Column(name = "return_url", length = 1000)
    private String returnUrl;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    @Column(name = "client_secret_hash", length = 64)
    private String clientSecretHash;

    @Column(name = "routing_strategy", length = 30)
    private String routingStrategy;

    @Column(name = "routing_rule_id")
    private UUID routingRuleId;

    @Column(name = "routing_explanation", columnDefinition = "TEXT")
    private String routingExplanation;

    @Column(name = "connector_code", length = 50)
    private String connectorCode;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private ConnectorMode mode;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "amount_refunded_minor", nullable = false)
    private long amountRefundedMinor;

    @Column(name = "failure_code", length = 100)
    private String failureCode;

    @Column(name = "failure_message", length = 500)
    private String failureMessage;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "succeeded_at")
    private Instant succeededAt;

    @Column(name = "succeeded_attempt_id")
    private UUID succeededAttemptId;

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    public Payment(UUID id, UUID merchantId, String orderId, long amountMinor, String currency, String paymentMethod,
                   String description, CustomerInfo customer, String returnUrl, Map<String, String> metadata,
                   String idempotencyKey, String requestHash, String clientSecretHash, Instant expiresAt, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.orderId = orderId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.paymentMethod = paymentMethod;
        this.description = description;
        if (customer != null) {
            this.customerId = customer.id();
            this.customerName = customer.name();
            this.customerEmail = customer.email();
            this.customerPhone = customer.phone();
        }
        this.returnUrl = returnUrl;
        this.metadataJson = metadata == null || metadata.isEmpty() ? null : Json.write(new TreeMap<>(metadata));
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.clientSecretHash = clientSecretHash;
        this.expiresAt = expiresAt;
        this.status = PaymentStatus.CREATED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    // ---- state changes (callers hold the payment row lock) ------------------------------------------------------

    public int nextAttemptNumber(Instant now) {
        attemptCount++;
        updatedAt = now;
        return attemptCount;
    }

    public void routed(String strategy, UUID ruleId, String explanationJson) {
        this.routingStrategy = strategy;
        this.routingRuleId = ruleId;
        this.routingExplanation = explanationJson;
    }

    public void requiresAction(String connector, ConnectorMode mode, Instant now) {
        this.status = PaymentStatus.REQUIRES_ACTION;
        this.connectorCode = connector;
        this.mode = mode;
        this.updatedAt = now;
    }

    /** The customer's last try failed; the payment stays open for another try. */
    public void attemptFailed(String code, String message, Instant now) {
        if (status == PaymentStatus.CREATED || status == PaymentStatus.PROCESSING) {
            status = PaymentStatus.REQUIRES_ACTION;
        }
        this.failureCode = code;
        this.failureMessage = truncate(message);
        this.updatedAt = now;
    }

    public void processing(String connector, ConnectorMode mode, Instant now) {
        this.status = PaymentStatus.PROCESSING;
        this.connectorCode = connector;
        this.mode = mode;
        this.updatedAt = now;
    }

    public void succeeded(UUID attemptId, String connector, ConnectorMode mode, String method, Instant now) {
        this.status = PaymentStatus.SUCCEEDED;
        this.succeededAttemptId = attemptId;
        this.succeededAt = now;
        this.connectorCode = connector;
        this.mode = mode;
        if (method != null && paymentMethod == null) {
            this.paymentMethod = method;
        }
        this.failureCode = null;
        this.failureMessage = null;
        this.updatedAt = now;
    }

    /** The gateway captured money that does not match the payment; an operator has to confirm what happened. */
    public void heldForReview(String connector, ConnectorMode mode, String code, String message, Instant now) {
        this.status = PaymentStatus.PROCESSING;
        this.connectorCode = connector;
        this.mode = mode;
        this.failureCode = code;
        this.failureMessage = truncate(message);
        this.updatedAt = now;
    }

    public void failed(String code, String message, Instant now) {
        this.status = PaymentStatus.FAILED;
        this.failureCode = code;
        this.failureMessage = truncate(message);
        this.updatedAt = now;
    }

    public void cancelled(String reason, Instant now) {
        this.status = PaymentStatus.CANCELLED;
        this.failureCode = "cancelled";
        this.failureMessage = truncate(reason);
        this.updatedAt = now;
    }

    public void expired(Instant now) {
        this.status = PaymentStatus.EXPIRED;
        if (failureCode == null) {
            this.failureCode = "expired";
            this.failureMessage = "The customer did not complete the payment before it expired.";
        }
        this.updatedAt = now;
    }

    /** Puts a payment that an operator confirmed as failed or paid into its final state. */
    public void resolvedManually(PaymentStatus target, String reason, Instant now) {
        this.status = target;
        if (target == PaymentStatus.SUCCEEDED) {
            this.succeededAt = this.succeededAt == null ? now : this.succeededAt;
            this.failureCode = null;
            this.failureMessage = null;
        } else {
            this.failureCode = "resolved_manually";
            this.failureMessage = truncate(reason);
        }
        this.updatedAt = now;
    }

    public void refunded(long amount, Instant now) {
        this.amountRefundedMinor += amount;
        this.updatedAt = now;
    }

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    // ---- reads ---------------------------------------------------------------------------------------------------

    public Map<String, String> metadata() {
        if (metadataJson == null || metadataJson.isBlank()) {
            return Map.of();
        }
        Map<String, String> parsed = Json.read(metadataJson, METADATA);
        return parsed == null ? Map.of() : parsed;
    }

    public CustomerInfo customer() {
        if (customerId == null && customerName == null && customerEmail == null && customerPhone == null) {
            return null;
        }
        return new CustomerInfo(customerId, customerName, customerEmail, customerPhone);
    }

    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }

    public long refundableAmount() {
        return status == PaymentStatus.SUCCEEDED ? Math.max(0, amountMinor - amountRefundedMinor) : 0;
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 500 ? value : value.substring(0, 500);
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public String getOrderId() { return orderId; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getPaymentMethod() { return paymentMethod; }
    public PaymentStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getDescription() { return description; }
    public String getCustomerEmail() { return customerEmail; }
    public String getReturnUrl() { return returnUrl; }
    public String getClientSecretHash() { return clientSecretHash; }
    public String getRoutingStrategy() { return routingStrategy; }
    public UUID getRoutingRuleId() { return routingRuleId; }
    public String getRoutingExplanation() { return routingExplanation; }
    public String getConnectorCode() { return connectorCode; }
    public ConnectorMode getMode() { return mode; }
    public int getAttemptCount() { return attemptCount; }
    public long getAmountRefundedMinor() { return amountRefundedMinor; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getSucceededAt() { return succeededAt; }
    public UUID getSucceededAttemptId() { return succeededAttemptId; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
