# Notification Service

Notification Service consumes order lifecycle events from Kafka and stores
idempotent, user-scoped inbox notifications in PostgreSQL. It does not send
email, SMS, or push notifications; those delivery providers are not configured.

## Events

- `flashsalex.order.created` creates an "Order received" inbox entry.
- `flashsalex.order.payment-recorded` creates a payment-confirmed or
  payment-failed entry.

Notifications are keyed by checkout ID and event type in the database. Kafka
uses at-least-once delivery, so repeated events do not create duplicate inbox
entries.

## API

The service validates the same HS256 JWT issuer and Base64 secret as User
Service. Requests use the authenticated JWT subject as the user ID.

- `GET /api/v1/notifications` returns the user's latest 100 notifications.
- `PATCH /api/v1/notifications/{notificationId}/read` marks one of that user's
  notifications as read.

## Run locally

Start PostgreSQL with `docker compose up -d`, ensure Kafka is available on
`localhost:9092`, and set the same `JWT_SECRET` and `JWT_ISSUER` used by
User Service. Then run `./mvnw spring-boot:run`. The service listens on port
`8090`; override `NOTIFICATION_DB_URL`, `KAFKA_BOOTSTRAP_SERVERS`, or
`SERVER_PORT` as needed.

## Tests

Run `./mvnw test`. Kafka consumer integration tests use an embedded broker and
H2 rather than requiring running infrastructure.
