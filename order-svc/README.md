# Order Service

Order Service stores an order's item/price snapshot and payment status in
MySQL. It does not retrieve live prices or process payment: Checkout supplies
the current-price snapshot and Order calculates the total.

## Run locally

Start MySQL with `docker compose up -d`, then run `./mvnw spring-boot:run`.
The service listens on port `8087`; MySQL is exposed on port `3307`. Override
the connection with `ORDER_DB_HOST`, `ORDER_DB_PORT`, `ORDER_DB_NAME`,
`ORDER_DB_USERNAME`, and `ORDER_DB_PASSWORD`.

## API

All paths use `/api/v1/orders` and require `X-User-Id`, supplied by a trusted
gateway or internal caller.

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/` | Create a pending-payment order from a checkout price snapshot |
| `GET` | `/{orderId}` | Get an order owned by the user |
| `POST` | `/{orderId}/payment-result` | Record the payment result from trusted checkout orchestration |

Create an order:

```http
POST http://localhost:8087/api/v1/orders
X-User-Id: 1001
Content-Type: application/json
```

```json
{
  "currency": "USD",
  "items": [
    { "productId": "product-123", "quantity": 2, "unitPrice": 19.99 },
    { "productId": "product-456", "quantity": 1, "unitPrice": 5.00 }
  ]
}
```

The service calculates the total (`44.98`) and creates the order with status
`PENDING_PAYMENT`. After payment, trusted checkout orchestration records its
result with the returned order ID:

```json
{
  "paymentId": "c1d9a24d-8be2-4c4a-9b7a-47b571301f32",
  "status": "SUCCEEDED"
}
```

Successful payment changes the order to `PLACED`; a declined payment changes
it to `PAYMENT_FAILED`. Repeating the same result is idempotent; a conflicting
second result returns `409 Conflict`.

## Checkout Kafka flow

After Inventory emits `flashsalex.inventory.reserved`, Checkout forwards the
snapshot on `flashsalex.order.create-requested`. Order creates one order per
checkout ID, then emits `flashsalex.order.created`. It consumes
`flashsalex.payment.completed` and emits
`flashsalex.order.payment-recorded` after persisting the payment result.
Configure `KAFKA_BOOTSTRAP_SERVERS` to the shared broker used by Checkout,
Inventory, and Payment. Kafka delivery is at least once; checkout ID uniqueness
and payment-result idempotency make replay safe.

Order statuses also include `SHIPPED`, `DELIVERED`, and `CANCELLED` for the
fulfillment lifecycle. A payment compensation event transitions a successfully
paid order to `REFUNDED`; duplicate refund and payment events are handled
idempotently. Shipment and cancellation transitions are not implemented.

The status endpoint is an internal integration surface, not a public
authorization mechanism. Do not allow arbitrary clients to supply
`X-User-Id` or payment results.

## Tests

Start MySQL with `docker compose up -d`, then run `./mvnw test`. Integration
tests use unique order records and do not clear the database.
