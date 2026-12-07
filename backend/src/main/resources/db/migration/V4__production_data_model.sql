-- =====================================================================
-- FluxPay V4: production data model
--
-- * identity: lockout tracking, named API keys, permission based roles
-- * connectors: per-merchant gateway credentials encrypted at rest
-- * payments: customer, routing decision, refund balance, expiry
-- * idempotency: in-progress records so concurrent retries are safe
-- * outbound merchant webhooks with signed, retried deliveries
-- * tenant scoped reconciliation, audit and webhook logs
--
-- Written in the common subset of PostgreSQL and H2 (PostgreSQL mode).
-- =====================================================================

-- ---------------------------------------------------------------------
-- Identity
-- ---------------------------------------------------------------------
ALTER TABLE users ADD COLUMN full_name VARCHAR(150);
ALTER TABLE users ADD COLUMN last_login_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN failed_login_count INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN locked_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN password_changed_at TIMESTAMP WITH TIME ZONE;
UPDATE users SET status = 'ACTIVE' WHERE status NOT IN ('ACTIVE', 'DISABLED');
UPDATE users SET password_changed_at = created_at WHERE password_changed_at IS NULL;

UPDATE merchant_users SET role = 'ADMIN' WHERE role IN ('MERCHANT_ADMIN', 'PLATFORM_ADMIN');
UPDATE merchant_users SET role = 'OPERATOR' WHERE role = 'MERCHANT_OPERATOR';
UPDATE merchant_users SET role = 'ANALYST' WHERE role = 'READ_ONLY_ANALYST';
UPDATE merchant_users SET role = 'ANALYST' WHERE role NOT IN ('ADMIN', 'DEVELOPER', 'OPERATOR', 'ANALYST');

ALTER TABLE api_credentials ADD COLUMN name VARCHAR(100);
ALTER TABLE api_credentials ADD COLUMN last_used_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE api_credentials ADD COLUMN created_by UUID;
UPDATE api_credentials SET name = 'Legacy key' WHERE name IS NULL;
ALTER TABLE api_credentials ALTER COLUMN name SET NOT NULL;

-- Revoke the two API keys that earlier versions published in source code and docs.
UPDATE api_credentials SET revoked_at = CURRENT_TIMESTAMP
 WHERE revoked_at IS NULL
   AND secret_hash IN ('9a86dbb77f0fcd6a4d73a38ee9e1f9c7af466bc3ff5bada4c24c0ac888b12c01',
                       'd30ae9115bf883d4bf72bf4cdfb10a6fa7e1c0923f2cbde2e1f8389d0456c99f');

CREATE UNIQUE INDEX uq_api_credentials_secret_hash ON api_credentials(secret_hash);
CREATE INDEX idx_api_credentials_merchant ON api_credentials(merchant_id, created_at);
CREATE INDEX idx_merchant_users_user ON merchant_users(user_id);

-- ---------------------------------------------------------------------
-- Merchants
-- ---------------------------------------------------------------------
ALTER TABLE merchants ADD COLUMN support_email VARCHAR(255);
ALTER TABLE merchants ADD COLUMN website_url VARCHAR(500);
ALTER TABLE merchants ADD COLUMN default_return_url VARCHAR(1000);
ALTER TABLE merchants ADD COLUMN country_code VARCHAR(2);
ALTER TABLE merchants ADD COLUMN brand_color VARCHAR(7);

-- ---------------------------------------------------------------------
-- Gateways and merchant connectors
-- ---------------------------------------------------------------------
UPDATE providers SET display_name = 'Stripe',
       capabilities_json = '{"integration":"Checkout Sessions","nextAction":"REDIRECT"}'
 WHERE code = 'stripe';
UPDATE providers SET display_name = 'Adyen',
       capabilities_json = '{"integration":"Pay by Link","nextAction":"REDIRECT"}'
 WHERE code = 'adyen';
UPDATE providers SET display_name = 'Razorpay',
       capabilities_json = '{"integration":"Orders + Standard Checkout","nextAction":"SDK"}'
 WHERE code = 'razorpay';
UPDATE providers SET display_name = 'PayU',
       capabilities_json = '{"integration":"Hosted Checkout","nextAction":"FORM_POST"}'
 WHERE code = 'payu';
UPDATE providers SET display_name = 'Cashfree',
       capabilities_json = '{"integration":"Orders + Checkout JS","nextAction":"SDK"}'
 WHERE code = 'cashfree';

ALTER TABLE merchant_provider_configs RENAME TO merchant_connectors;
ALTER TABLE merchant_connectors ADD COLUMN mode VARCHAR(10) NOT NULL DEFAULT 'TEST';
ALTER TABLE merchant_connectors ADD COLUMN credentials_ciphertext TEXT;
ALTER TABLE merchant_connectors ADD COLUMN credentials_hint VARCHAR(255);
ALTER TABLE merchant_connectors ADD COLUMN created_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE merchant_connectors ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE merchant_connectors ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
UPDATE merchant_connectors SET created_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP;
ALTER TABLE merchant_connectors ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE merchant_connectors ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE merchant_connectors DROP COLUMN encrypted_config_reference;

-- ---------------------------------------------------------------------
-- Routing rules
-- ---------------------------------------------------------------------
ALTER TABLE routing_rules ADD COLUMN description VARCHAR(500);
ALTER TABLE routing_rules ADD COLUMN connectors_json TEXT;
ALTER TABLE routing_rules ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
UPDATE routing_rules SET connectors_json = '[]', updated_at = created_at;
-- Earlier rules were never evaluated; keep them for reference but disabled until reviewed.
UPDATE routing_rules SET enabled = FALSE, conditions_json = '{}',
       description = 'Imported from an earlier version. Review the conditions and connectors, then enable.';
UPDATE routing_rules SET strategy = 'PRIORITY' WHERE strategy NOT IN ('PRIORITY', 'WEIGHTED', 'SUCCESS_RATE');
ALTER TABLE routing_rules ALTER COLUMN connectors_json SET NOT NULL;
ALTER TABLE routing_rules ALTER COLUMN updated_at SET NOT NULL;
CREATE INDEX idx_routing_rules_merchant ON routing_rules(merchant_id, priority);

-- ---------------------------------------------------------------------
-- Payments and attempts
-- ---------------------------------------------------------------------
ALTER TABLE payments ADD COLUMN description VARCHAR(500);
ALTER TABLE payments ADD COLUMN customer_id VARCHAR(100);
ALTER TABLE payments ADD COLUMN customer_name VARCHAR(150);
ALTER TABLE payments ADD COLUMN customer_email VARCHAR(255);
ALTER TABLE payments ADD COLUMN customer_phone VARCHAR(32);
ALTER TABLE payments ADD COLUMN return_url VARCHAR(1000);
ALTER TABLE payments ADD COLUMN metadata_json TEXT;
ALTER TABLE payments ADD COLUMN client_secret_hash VARCHAR(64);
ALTER TABLE payments ADD COLUMN routing_strategy VARCHAR(30);
ALTER TABLE payments ADD COLUMN routing_rule_id UUID;
ALTER TABLE payments ADD COLUMN routing_explanation TEXT;
ALTER TABLE payments ADD COLUMN connector_code VARCHAR(50);
ALTER TABLE payments ADD COLUMN mode VARCHAR(10);
ALTER TABLE payments ADD COLUMN attempt_count INT NOT NULL DEFAULT 0;
ALTER TABLE payments ADD COLUMN amount_refunded_minor BIGINT NOT NULL DEFAULT 0;
ALTER TABLE payments ADD COLUMN failure_code VARCHAR(100);
ALTER TABLE payments ADD COLUMN failure_message VARCHAR(500);
ALTER TABLE payments ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payments ADD COLUMN succeeded_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payments ADD COLUMN succeeded_attempt_id UUID;
-- The customer may pick the method on the gateway page, so it is optional now.
ALTER TABLE payments ALTER COLUMN payment_method DROP NOT NULL;

UPDATE payments SET status = 'PROCESSING' WHERE status = 'PENDING';
UPDATE payments SET status = 'SUCCEEDED' WHERE status IN ('PARTIALLY_REFUNDED', 'REFUNDED');
UPDATE payments p SET amount_refunded_minor = COALESCE(
    (SELECT SUM(r.amount_minor) FROM refunds r WHERE r.payment_id = p.id AND r.status = 'SUCCEEDED'), 0);
UPDATE payments p SET attempt_count = (SELECT COUNT(*) FROM payment_attempts a WHERE a.payment_id = p.id);

-- Make idempotency keys unique per merchant (keep the oldest, suffix later duplicates).
UPDATE payments p
   SET idempotency_key = SUBSTRING(p.idempotency_key, 1, 200) || ':' || CAST(p.id AS VARCHAR(36))
 WHERE EXISTS (SELECT 1 FROM payments q
                WHERE q.merchant_id = p.merchant_id
                  AND q.idempotency_key = p.idempotency_key
                  AND q.id <> p.id
                  AND (q.created_at < p.created_at
                       OR (q.created_at = p.created_at AND CAST(q.id AS VARCHAR(36)) < CAST(p.id AS VARCHAR(36)))));
CREATE UNIQUE INDEX uq_payments_merchant_idempotency ON payments(merchant_id, idempotency_key);
CREATE INDEX idx_payments_status_expires ON payments(status, expires_at);

ALTER TABLE payment_attempts ADD COLUMN connector_id UUID;
ALTER TABLE payment_attempts ADD COLUMN provider_transaction_id VARCHAR(255);
ALTER TABLE payment_attempts ADD COLUMN next_action_json TEXT;
ALTER TABLE payment_attempts ADD COLUMN latency_ms BIGINT;
ALTER TABLE payment_attempts ADD COLUMN raw_status VARCHAR(100);
ALTER TABLE payment_attempts ADD COLUMN payment_method VARCHAR(50);
ALTER TABLE payment_attempts ADD COLUMN mode VARCHAR(10);
ALTER TABLE payment_attempts ADD COLUMN credential_source VARCHAR(10);
ALTER TABLE payment_attempts ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payment_attempts ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
UPDATE payment_attempts SET updated_at = COALESCE(completed_at, submitted_at);
ALTER TABLE payment_attempts ALTER COLUMN updated_at SET NOT NULL;
UPDATE payment_attempts SET status = 'INITIATING' WHERE status IN ('CREATED', 'SUBMITTED');
UPDATE payment_attempts SET status = 'PROCESSING' WHERE status IN ('PENDING', 'UNKNOWN', 'RECONCILIATION_REQUIRED');
CREATE INDEX idx_payment_attempts_status_submitted ON payment_attempts(status, submitted_at);
CREATE INDEX idx_payment_attempts_provider_txn ON payment_attempts(provider_transaction_id);

-- Payments and attempts that earlier versions left open cannot be followed up at the gateway (they carry no
-- credential source), so close them instead of polling them forever.
UPDATE payment_attempts
   SET status = 'ERROR', failure_code = 'legacy_open_attempt',
       failure_message_safe = 'Left open by an earlier FluxPay version.',
       completed_at = COALESCE(completed_at, updated_at)
 WHERE status IN ('INITIATING', 'REQUIRES_ACTION', 'PROCESSING');
UPDATE payments
   SET status = 'EXPIRED', failure_code = 'legacy_open_payment',
       failure_message = 'Left open by an earlier FluxPay version. Check the gateway dashboard before fulfilling.'
 WHERE status IN ('CREATED', 'REQUIRES_ACTION', 'PROCESSING');

-- ---------------------------------------------------------------------
-- Refunds
-- ---------------------------------------------------------------------
ALTER TABLE refunds ADD COLUMN attempt_id UUID;
ALTER TABLE refunds ADD COLUMN provider_code VARCHAR(50);
ALTER TABLE refunds ADD COLUMN failure_code VARCHAR(100);
ALTER TABLE refunds ADD COLUMN failure_message VARCHAR(500);
ALTER TABLE refunds ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE refunds ADD COLUMN created_by VARCHAR(255);
ALTER TABLE refunds ADD COLUMN request_hash VARCHAR(64);
UPDATE refunds r
   SET idempotency_key = SUBSTRING(r.idempotency_key, 1, 200) || ':' || CAST(r.id AS VARCHAR(36))
 WHERE EXISTS (SELECT 1 FROM refunds q
                WHERE q.merchant_id = r.merchant_id
                  AND q.idempotency_key = r.idempotency_key
                  AND q.id <> r.id
                  AND (q.created_at < r.created_at
                       OR (q.created_at = r.created_at AND CAST(q.id AS VARCHAR(36)) < CAST(r.id AS VARCHAR(36)))));
CREATE UNIQUE INDEX uq_refunds_merchant_idempotency ON refunds(merchant_id, idempotency_key);
CREATE INDEX idx_refunds_status_created ON refunds(status, created_at);
CREATE INDEX idx_refunds_provider_ref ON refunds(provider_refund_reference);

-- ---------------------------------------------------------------------
-- Idempotency: payments and refunds carry their own unique (merchant_id, idempotency_key) and request
-- fingerprint, so the separate idempotency table is no longer used.
-- ---------------------------------------------------------------------
DROP TABLE idempotency_records;

-- ---------------------------------------------------------------------
-- Inbound gateway webhooks
-- ---------------------------------------------------------------------
ALTER TABLE webhook_events ADD COLUMN merchant_id UUID;
ALTER TABLE webhook_events ADD COLUMN connector_id UUID;
ALTER TABLE webhook_events ADD COLUMN payment_id UUID;
ALTER TABLE webhook_events ADD COLUMN attempt_id UUID;
ALTER TABLE webhook_events ADD COLUMN refund_id UUID;
ALTER TABLE webhook_events ADD COLUMN normalized_json TEXT;
ALTER TABLE webhook_events ADD COLUMN error_message VARCHAR(500);
CREATE INDEX idx_webhook_events_merchant_received ON webhook_events(merchant_id, received_at);

-- ---------------------------------------------------------------------
-- Outbox
-- ---------------------------------------------------------------------
ALTER TABLE outbox_events ADD COLUMN merchant_id UUID;
ALTER TABLE outbox_events ADD COLUMN last_error VARCHAR(500);
ALTER TABLE outbox_events ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE outbox_events ADD COLUMN locked_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE outbox_events ADD COLUMN claim_token UUID;
UPDATE outbox_events o SET merchant_id = (SELECT p.merchant_id FROM payments p WHERE p.id = o.aggregate_id)
 WHERE o.merchant_id IS NULL;
UPDATE outbox_events o SET merchant_id = (SELECT r.merchant_id FROM refunds r WHERE r.id = o.aggregate_id)
 WHERE o.merchant_id IS NULL;
-- Events written by earlier versions were never delivered to merchants; do not fan them out now.
UPDATE outbox_events SET published_at = CURRENT_TIMESTAMP WHERE published_at IS NULL;
CREATE INDEX idx_outbox_merchant_occurred ON outbox_events(merchant_id, occurred_at);
CREATE INDEX idx_outbox_aggregate ON outbox_events(aggregate_id, occurred_at);

-- ---------------------------------------------------------------------
-- Reconciliation
-- ---------------------------------------------------------------------
ALTER TABLE reconciliation_cases ADD COLUMN merchant_id UUID;
ALTER TABLE reconciliation_cases ADD COLUMN case_type VARCHAR(50);
ALTER TABLE reconciliation_cases ADD COLUMN refund_id UUID;
ALTER TABLE reconciliation_cases ADD COLUMN details TEXT;
ALTER TABLE reconciliation_cases ADD COLUMN resolved_by VARCHAR(255);
UPDATE reconciliation_cases c SET merchant_id = (SELECT p.merchant_id FROM payments p WHERE p.id = c.payment_id);
UPDATE reconciliation_cases SET case_type = 'STATUS_MISMATCH' WHERE case_type IS NULL;
UPDATE reconciliation_cases SET case_status = 'OPEN' WHERE case_status NOT IN ('OPEN', 'RESOLVED');
ALTER TABLE reconciliation_cases ALTER COLUMN merchant_id SET NOT NULL;
ALTER TABLE reconciliation_cases ALTER COLUMN case_type SET NOT NULL;
CREATE INDEX idx_reconciliation_merchant_status ON reconciliation_cases(merchant_id, case_status, created_at);

-- ---------------------------------------------------------------------
-- Audit
-- ---------------------------------------------------------------------
ALTER TABLE audit_logs ADD COLUMN actor_type VARCHAR(20);
ALTER TABLE audit_logs ADD COLUMN actor_label VARCHAR(255);
ALTER TABLE audit_logs ADD COLUMN ip_address VARCHAR(64);
UPDATE audit_logs SET actor_type = 'USER' WHERE actor_type IS NULL;

-- ---------------------------------------------------------------------
-- Outbound merchant webhooks
-- ---------------------------------------------------------------------
CREATE TABLE webhook_endpoints (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    url VARCHAR(1000) NOT NULL,
    description VARCHAR(255),
    secret_ciphertext TEXT NOT NULL,
    enabled_events VARCHAR(2000) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_webhook_endpoints_merchant ON webhook_endpoints(merchant_id);

CREATE TABLE webhook_deliveries (
    id UUID PRIMARY KEY,
    endpoint_id UUID NOT NULL REFERENCES webhook_endpoints(id) ON DELETE CASCADE,
    merchant_id UUID NOT NULL,
    event_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    last_response_status INT,
    last_response_body VARCHAR(1000),
    last_error VARCHAR(500),
    last_duration_ms BIGINT,
    locked_until TIMESTAMP WITH TIME ZONE,
    claim_token UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_webhook_delivery UNIQUE (endpoint_id, event_id)
);
CREATE INDEX idx_webhook_deliveries_due ON webhook_deliveries(status, next_attempt_at);
CREATE INDEX idx_webhook_deliveries_endpoint ON webhook_deliveries(endpoint_id, created_at);
CREATE INDEX idx_webhook_deliveries_merchant ON webhook_deliveries(merchant_id, created_at);

-- ---------------------------------------------------------------------
-- Cluster-wide locks for scheduled jobs
-- ---------------------------------------------------------------------
CREATE TABLE job_locks (
    name VARCHAR(100) PRIMARY KEY,
    locked_until TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_by VARCHAR(100) NOT NULL
);
