# Checkout Service

Checkout Service loads the authenticated user's cart, refreshes product prices,
persists a checkout record, and starts an asynchronous Kafka saga. Checkout
status and generated order/payment IDs are available through a status endpoint.

## Run locally

From this directory, run `docker compose up -d` to start Kafka and Checkout's
MySQL database. Start Cart, Product, Inventory, Order, and Payment Services,
then run `./mvnw spring-boot:run`. Checkout listens on port `8088`. Configure
`KAFKA_BOOTSTRAP_SERVERS`, `CART_SERVICE_URL`, and `PRODUCT_SERVICE_URL` to
override local defaults. All participating services should use the same Kafka
broker and have `KAFKA_LISTENERS_ENABLED` enabled (the default).

## API

`POST /api/v1/checkouts` requires `X-User-Id`. Checkout items are read from
Cart Service; prices and currency are refreshed from Product Service.

```http
POST http://localhost:8088/api/v1/checkouts
X-User-Id: 1001
Idempotency-Key: checkout-1001-001
Content-Type: application/json
```

```json
{
  "mockOutcome": "APPROVE"
}
```

The endpoint returns `202 Accepted` with a checkout ID and `PENDING` status.
The `(user ID, Idempotency-Key)` pair makes HTTP retries return the same
checkout. Reusing the key with a different mock outcome returns `409 Conflict`.

Poll the status:

```http
GET http://localhost:8088/api/v1/checkouts/{checkoutId}
X-User-Id: 1001
```

The flow is: Checkout publishes `flashsalex.checkout.requested`; Inventory
reserves stock and emits `flashsalex.inventory.reserved` (or
`flashsalex.inventory.reserve-failed`); Checkout forwards successful
reservations on `flashsalex.order.create-requested`; Order creates one order
per checkout and emits `flashsalex.order.created`; Checkout requests payment through
`flashsalex.payment.process-requested`; Payment emits
`flashsalex.payment.completed`; Order records the result and emits
`flashsalex.order.payment-recorded`; Checkout requests inventory confirmation
or release; Inventory emits `flashsalex.inventory.finalized`. Successful
payment confirms stock, places the order, clears the cart, and marks checkout
`COMPLETED`. Declined payment releases stock and ends as `PAYMENT_FAILED`.
Reservation failure ends as `FAILED` without creating an order.

Consumers use the checkout ID as the Kafka key and persist idempotency in their
own service database. They publish downstream events synchronously and rely on
Kafka redelivery after processing failures; this is at-least-once delivery,
not a distributed transaction. Checkout retries any initial event not
acknowledged by Kafka after service restarts. It also persists and retries
inventory-finalization commands. If Inventory explicitly rejects finalization
after a successful payment, Checkout requests an idempotent mock refund and
reservation release. The checkout becomes `COMPENSATED` only after both results
are confirmed; unresolved work remains visible as `RECONCILIATION_REQUIRED` and
continues retrying. Polling the checkout response exposes the recovery state,
attempt counts, and confirmations. These refunds only update the simulated
Payment Service record; no payment provider is integrated.

Shipping, cancellation, and automatic reservation expiry are not part of this
checkout saga. An authenticated gateway must set `X-User-Id`; that header alone
is not authentication.

## Tests

Run `./mvnw test`.
