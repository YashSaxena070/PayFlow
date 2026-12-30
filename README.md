# FluxPay — payment orchestration

FluxPay sits between your application and your payment gateways. You create a payment with one API call; FluxPay
routes it to Stripe, Razorpay, Cashfree, PayU or Adyen by your rules, fails over when a gateway errors, hosts the
checkout, keeps payment state in sync from gateway webhooks and polling, sends you signed webhooks, and flags
mismatches for reconciliation.

## What's included

- **Payments API** with idempotency keys, hosted checkout links, retries across gateways and partial refunds.
- **Routing rules** by currency, method, amount and metadata, using priority, weighted split or success-rate
  strategies, plus a simulator that shows the route a payment would take.
- **Connectors** with per-merchant credentials (AES-GCM encrypted) or platform credentials from the environment,
  a connection test, and circuit breakers.
- **Webhooks**: an outbox with lease-based delivery, HMAC-SHA256 signatures (`FluxPay-Signature: t=…,v1=…`),
  exponential backoff (up to 12 attempts), replay and a delivery log.
- **Reconciliation cases** for amount mismatches, stuck refunds and late settlements.
- **Teams and API keys**: roles with permissions, `pf_test_` / `pf_live_` keys with scopes and expiry, and an
  audit log.
- **Dashboard** (React) for all of the above, and the customer-facing checkout.

API reference: `/docs` (Swagger UI) on a running API.

## Run with Docker

```bash
cp .env.example .env
# Fill in DATABASE_PASSWORD, PAYFLOW_JWT_SECRET (openssl rand -base64 48)
# and PAYFLOW_ENCRYPTION_KEY (openssl rand -base64 32).
docker compose -f infrastructure/docker-compose.yml --env-file .env up -d --build
```

Open http://localhost:8088, create an account and connect a gateway under **Connectors**. Compose refuses to start
while a required secret is missing. The API listens on 127.0.0.1:8080; the dashboard proxies `/api` to it.

## Develop locally

Requirements: Java 21, Node 20, and PostgreSQL 16 (or Docker for it).

```bash
docker compose -f infrastructure/docker-compose.yml --env-file .env up -d postgres   # optional
./mvnw -pl backend spring-boot:run       # reads ../.env; SPRING_PROFILES_ACTIVE=local
npm --prefix frontend install && npm --prefix frontend run dev                       # http://localhost:5173
```

The `local` profile reads the repository `.env` (real environment variables win), generates throwaway secrets when
none are set, and falls back to an in-memory database if PostgreSQL is unreachable. Other profiles never do either.
Leave `VITE_API_URL` unset: the dev server proxies `/api` to the backend (`FLUXPAY_DEV_API_PROXY` overrides the
target).

Tests: `./mvnw -pl backend test` and `npm --prefix frontend run build`.

## Configuration

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | PostgreSQL; `postgres://user:pass@host/db` URLs are accepted too |
| `PAYFLOW_JWT_SECRET` | Signs dashboard sessions (at least 32 bytes) |
| `PAYFLOW_ENCRYPTION_KEY` | 32-byte key (base64 or hex) for stored gateway credentials; keep it stable |
| `PAYFLOW_PUBLIC_API_URL` | Public API origin, used in gateway webhook URLs |
| `PAYFLOW_CHECKOUT_URL` | Public dashboard/checkout origin, used in checkout links |
| `PAYFLOW_CORS_ALLOWED_ORIGINS` | Origins allowed to call the API from a browser |
| `PAYFLOW_SIGNUP_ENABLED` | Allow self-service sign-up (default `true`) |
| `PAYFLOW_PLATFORM_CREDENTIALS_ENABLED` | Let merchants without their own keys use the platform gateway keys below (default `false`: every merchant connects its own accounts; enable only for a single-merchant deployment) |
| `PAYFLOW_CLIENT_IP_HEADER` | Header your edge proxy sets to the real client IP, for rate limits (`True-Client-IP` by default on Render). Never `X-Forwarded-For` |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | SMTP server for account email: sign-up verification, and alerts when gateway keys, two-factor or the password change. Without `SPRING_MAIL_HOST` no email is sent and verification is not enforced |
| `PAYFLOW_EMAIL_FROM` | Sender address for account email |
| `PAYFLOW_EMAIL_VERIFICATION_REQUIRED` | Require a confirmed email before adding gateway keys or API keys (default `true`; only applies when SMTP is configured) |
| `STRIPE_SECRET_KEY`, `RAZORPAY_KEY_ID`/`_SECRET`, `CASHFREE_APP_ID`/`_SECRET_KEY`, `PAYU_MERCHANT_KEY`/`_SALT`, `ADYEN_API_KEY`/`_MERCHANT_ACCOUNT` | Optional platform gateway accounts |
| `PAYFLOW_DOTENV_ENABLED` | Set to `false` to never read a `.env` file (the Docker image does) |

See `.env.example` for the full list.

## Integrate

```bash
curl -X POST https://your-fluxpay/api/v1/payments \
  -H "Authorization: Bearer pf_test_…" \
  -H "Idempotency-Key: order-1001" \
  -H "Content-Type: application/json" \
  -d '{"amount": 49900, "currency": "INR", "orderId": "1001", "returnUrl": "https://shop.example.com/orders/1001"}'
```

Send the customer to the returned `checkoutUrl`. Fulfil the order when your endpoint receives `payment.succeeded`,
after checking the `FluxPay-Signature` header: HMAC-SHA256 of `"{t}.{body}"` with your endpoint secret, within 5
minutes of `t`.
