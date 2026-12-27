# Payment Service

Payment Service records payment outcomes in PostgreSQL. This implementation
uses a mock gateway for local integration only; it does not connect to a real
payment processor and does not accept or store card numbers or CVVs.

## Run locally

Start PostgreSQL with `docker compose up -d`, then run `./mvnw spring-boot:run`.
The service listens on port `8086`. Configure the database with
`PAYMENT_DB_URL`, `PAYMENT_DB_USERNAME`, and `PAYMENT_DB_PASSWORD`.
`PAYMENT_MOCK_MODE` defaults to `true`; setting it to `false` makes payment
requests return `503` until a real provider is implemented.

## API

`POST /api/v1/payments` requires `X-User-Id` and `Idempotency-Key` headers.
The user ID must be injected by a trusted internal gateway/checkout caller.
The idempotency key ensures retries return the original payment rather than
creating another attempt. Reusing the key with different values returns
`409 Conflict`.

Example approval:

```http
POST http://localhost:8086/api/v1/payments
X-User-Id: 1001
Idempotency-Key: order-123-payment-1
Content-Type: application/json
```

```json
{
  "orderId": "c1d9a24d-8be2-4c4a-9b7a-47b571301f32",
  "amount": 39.98,
  "currency": "USD",
  "mockOutcome": "APPROVE"
}
```

Use `"mockOutcome": "DECLINE"` to exercise a failed payment. Read a payment
with `GET /api/v1/payments/{paymentId}` and the same `X-User-Id`.

The amount and currency are expected to come from the trusted Checkout
Service after it calculates the order total; do not expose this endpoint
directly to untrusted clients.

## Checkout Kafka flow

Payment consumes `flashsalex.payment.process-requested`, uses a deterministic
checkout-scoped idempotency key, records the mock outcome, and emits
`flashsalex.payment.completed`. For Checkout compensation, Payment consumes
`flashsalex.payment.refund-requested`, idempotently marks an approved mock
payment `REFUNDED`, and emits the result on `flashsalex.payment.completed`.
Set `KAFKA_BOOTSTRAP_SERVERS` to the same broker used by Checkout, Inventory,
and Order. Payment remains a mock; no card data or real provider is involved
in this event flow.

## Tests

Start PostgreSQL with `docker compose up -d`, then run `./mvnw test`. Tests use
the same PostgreSQL service and remove payment records before each test.
