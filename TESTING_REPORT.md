# FlashSaleX Testing Report

## Scope and architecture

FlashSaleX is a Spring Boot microservices application behind an API Gateway.
Its services own separate stores: User (MySQL), Product (MongoDB), Cart
(PostgreSQL), Checkout (MySQL), Inventory (PostgreSQL), Payment (PostgreSQL),
Order (MySQL), Notification (PostgreSQL), and Search (Elasticsearch). Kafka
carries checkout choreography events and product CDC events. CDC reads MongoDB
change streams and publishes the product search projection to Kafka. **Redis
is not implemented or required for current inventory correctness or the CDC
flow. The API Gateway rate limiter is process-local; a shared Redis-backed
limiter may be appropriate if multiple gateway replicas need one coordinated
rate limit. That is a future scaling concern, not a current Redis dependency.

The full project documentation and architecture diagram are in
[README.md](./README.md).

## Purchase flow

1. A client submits a checkout request to the API Gateway with a JWT and an
   `Idempotency-Key`. The gateway validates the JWT and forwards the verified
   user ID as `X-User-Id`.
2. Checkout fetches that user's cart and product details over HTTP, calculates
   the order total, persists the checkout and its event payload, then publishes
   `CHECKOUT_REQUESTED` to Kafka.
3. Inventory consumes the event and reserves stock within a database
   transaction. It locks each stock row with a pessimistic write lock in
   product-ID order, checks available stock, updates reserved quantity, and
   creates the reservation. A failed multi-product reserve rolls back the
   transaction.
4. The saga proceeds asynchronously through order creation and simulated
   payment. On payment success, Inventory finalizes the reservation (reduces
   on-hand and reserved quantities); on failure, it releases the reservation.
   Checkout exposes its state for polling.

The stock invariant is `available = quantity_on_hand - reserved_quantity`.
Pessimistic row locking serializes competing changes for the same product in
the database; different product rows can proceed independently. Checkout
idempotency is per `(user ID, Idempotency-Key)`. Inventory reservation retries
are deduplicated by checkout ID. Different idempotency keys are distinct
checkout attempts; the application does not impose a one-purchase-per-user
policy.

## Existing automated tests

The repository has Maven unit and integration tests across the services:
gateway routing/rate limiting, User API integration, Product service and
repository behavior, Cart application context, Checkout service/application
tests, Inventory service integration, Payment and Order persistence/workflow,
Search CDC consumption, Notification Kafka integration, and CDC event mapping.
The earlier HTTP results below used a Python standard-library client. A
reusable k6 Inventory profile with a live web dashboard and HTML export is
available at [tests/k6/README.md](./tests/k6/README.md); it has now been run
against both an isolated Inventory stack and the bounded saga test stack, with
results recorded below. A live checkout saga also completed through Checkout,
Inventory, Order, and Payment; it used the Checkout API directly rather than
traversing the Gateway or validating a JWT. The existing suites exercise
correctness but do not by themselves establish full-system throughput or
capacity.

## Test campaign results

The following focused suites passed (44 test methods total). Database-backed
tests used disposable local test databases; suites using H2 or mocks do not
prove the behavior of the production database or complete multi-service flow.

| Service / suite | Result | Test environment |
| --- | --- | --- |
| Inventory | 7 passed | H2; includes 1,000 bounded-worker reservation correctness test |
| API Gateway | 5 passed | Routing, authentication, and rate-limiter tests |
| User | 4 passed | H2 API integration |
| Cart | 1 passed | H2 application-context test |
| Checkout | 3 passed | H2 application context and mocked workflow tests |
| Order | 6 passed | Disposable MySQL 8.4 |
| Payment | 4 passed | Disposable PostgreSQL 17 |
| Notification | 1 passed | Embedded Kafka and H2; duplicate event delivery |
| CDC | 4 passed | Event mapper and CDC-disabled application context |
| Search | 4 passed | Consumer unit tests with mocked index |
| Product | 5 passed | Business-logic unit tests plus MongoDB 7 repository/API integration |

Search's automated consumer tests use a mocked index; the live check below
exercises the actual MongoDB change-stream -> CDC -> Kafka -> Elasticsearch /
Search path. The live checkout checks below exercise the saga, but not the
Gateway/JWT entry path or a sustained full-system load.

### Additional container-level checks

These are live test-stack checks and are not included in the 44 automated test
method count.

| Check | Result | Evidence / limitation |
| --- | --- | --- |
| Inventory request burst | **PASS — bounded burst** | Direct Inventory API baseline: 100 requests / 100 workers. Burst: 1,000 requests / 200 workers. Exactly 100 returned `201`, 900 returned `409`; final stock was on-hand 100, reserved 100, available 0. This is not a 1,000-virtual-user run or a full checkout path. |
| k6 Inventory spike and dashboard | **PASS — 50 VUs** | 70-second run against direct Inventory API: 187,621 iterations, 100 reservation successes, 187,521 expected stock rejections, 2,670.9 HTTP requests/sec, p50 8.34 ms, p95 21.40 ms, max 166.96 ms. HTTP failures, unexpected responses, and inventory invariant failures were all zero; final stock conservation check passed. The live dashboard responded and the HTML export worked. No p99 was captured in this run. This is not a full checkout path or 1,000-VU capacity test. |
| k6 Inventory contention burst | **PASS — 1,000 VUs** | One reservation attempt per VU after a 5-second synchronization pause against the live Inventory service: 1,000 iterations, 100 successes, 900 expected stock rejections, peak 1,000 VUs. Throughput was 80.38 HTTP requests/sec across the synchronized run; p50 2.41 s, p95 2.79 s, p99 2.87 s, max 3.18 s. HTTP failures, unexpected responses, and inventory invariant failures were zero; the final conservation check passed. This is a one-shot direct-Inventory contention test, not sustained full-system capacity. |
| Checkout saga smoke and compensation | **PASS — live multi-service flow** | An approved checkout reached `COMPLETED`, created order/payment IDs, reduced stock from 5 to 4, released all reservation quantity, and cleared the cart. A declined payment reached `PAYMENT_FAILED` and restored all stock; a quantity-2 request against stock 1 reached `FAILED` without an order/payment and left inventory unchanged. Calls entered through Checkout directly with `X-User-Id`; Gateway/JWT and multi-user saga load were not part of this test. |
| Payment/inventory recovery implementation | **PASS — component tests; live saga pending** | Checkout unit tests verify replay of the persisted inventory-finalization command, compensation requests after an explicit finalization failure, and waiting for both refund and release confirmations. Payment and Order unit tests verify idempotent mock refunds and refund-state handling; the Notification Kafka integration test accepts duplicate refund events. A full multi-service Kafka/database failure-injection test of the new refund path was not run; refunds update only the simulated payment record. |
| Concurrent checkout idempotency | **PASS — two duplicate requests** | Two simultaneous POSTs with the same user and idempotency key both returned `202` and the same checkout ID. The saga completed once and consumed exactly one unit of stock. Higher duplicate fan-in was not measured. |
| Kafka outage and recovery | **PASS — single broker / Inventory consumer** | Stopped the isolated Kafka broker for 5 seconds; Inventory remained running and its health endpoint returned HTTP 200/UP. After broker restart, a checkout event was consumed, an `INVENTORY_RESERVED` event was published, and stock changed from 0 to 1 reserved. No event was submitted while Kafka was down; multi-broker failure and buffered-producer behavior remain untested. |
| MongoDB CDC to Search | **PASS — live insert, update, delete** | Inserted, updated, and deleted a product in a MongoDB replica set. Verified the CDC event on Kafka and verified the indexed product and its updated price through the Search API, followed by its removal. Elasticsearch disk-allocation thresholds were disabled only on this disposable node because the host exceeded its disk watermark; this is not a production configuration. |

## Progress

Progress is measured against the ten requested testing areas. `N/A` is not
counted as complete. Correctness tests using H2 are not a PostgreSQL benchmark
and do not establish production capacity.

| # | Area | Status | Evidence / limitation |
| --- | --- | --- | --- |
| 1 | Concurrent purchase handling | **PASS — bounded Inventory contention** | H2 and PostgreSQL-backed tests plus the synchronized k6 run of 1,000 one-shot VUs all preserved the stock invariant: with 100 units, exactly 100 reservations succeeded and 900 were rejected. The k6 test peaked at 1,000 active VUs, but targeted Inventory directly rather than the Gateway or Checkout saga. |
| 2 | Inventory consistency | **PASS — bounded scope** | H2 concurrency/rollback tests, PostgreSQL-backed Inventory contention, and the full saga compensation checks ended without negative or stranded stock. The k6 one-shot run ended with 100 successes against 100 stock and passed the conservation invariant. |
| 3 | Idempotency | **PASS — focused live concurrency** | Inventory retry by checkout ID and Order/Payment idempotency are covered in service integration tests. Two simultaneous full-saga checkout requests with the same user and key returned the same checkout ID and resulted in one stock consumption. Larger duplicate fan-in remains untested. |
| 4 | Database transaction / rollback | **PASS — Inventory test scope** | Inventory multi-product failure verifies rollback in the service integration tests. This is not a simulated process crash in the middle of a production-database transaction. |
| 5 | Redis/cache failure | **N/A for current stack** | Redis and application caching are not implemented, so there is no Redis dependency to fail or cache invalidation to test. If Gateway is scaled to multiple replicas, separately evaluate the current process-local limiter or add/test a shared limiter (for example, Redis-backed). Redis is not needed to prevent inventory oversell. |
| 6 | Dependency failure and recovery | **PARTIAL PASS — PostgreSQL and Kafka** | With Inventory's PostgreSQL stopped, health returned 503/DOWN in about 5.03 s and the stock endpoint returned 500 in about 5.03 s; health recovered after PostgreSQL restarted. During a 5-second single-broker Kafka outage, Inventory stayed running and health stayed UP; after restart, a new event was consumed and produced the expected reservation. No event was submitted while Kafka was offline. The stock endpoint's 500 response merits an API error-contract review; service crashes and multi-broker/network failures remain untested. |
| 7 | Load test and latency/throughput | **PASS — Inventory only** | Local direct-Inventory Python and k6 measurements are below. The 50-VU looping profile reached 2,670.9 requests/sec; the synchronized 1,000-VU one-shot profile captured p50/p95/p99 of 2.41/2.79/2.87 s. These are bounded Inventory-only results, not full-system or production capacity claims. |
| 8 | Spike test | **PARTIAL — 1,000-VU Inventory burst** | The 1,000-VU one-shot reservation burst reached 1,000 active VUs and preserved the stock invariant. It excludes Gateway/Checkout load and does not measure a sustained 1,000-VU workload. |
| 9 | Observability | **PARTIAL** | Captured HTTP outcomes, latency percentiles, RPS, final stock invariant, actuator health, and a post-run Docker resource sample. The live CDC/Search path was verified through API results and events, but no sustained CPU/memory, DB lock/connection, Kafka lag, distributed traces, or cross-service metrics were collected. |
| 10 | Security and API reliability | **PASS — selected cases** | Gateway routing/authentication/rate-limiter tests (5), User API integration tests (4), Order ownership tests, and Inventory invalid quantity/adjustment requests (HTTP 400) passed. This is not a full security audit; rate limits across gateway replicas are not tested. |

**Progress: 6/10 fully verified**; three are partially verified, and
Redis/cache is not applicable. Inventory, Gateway, User, Cart, Checkout,
Order, Payment, Notification, CDC, Search, and Product focused suites passed
as listed above. The initial Order integration attempt could not connect to
MySQL; after starting isolated MySQL 8.4, all six Order tests passed.

### Inventory HTTP load measurements

The test client directly called `localhost:18085` (Inventory) against the
local test-only Inventory image and PostgreSQL. Kafka listeners were disabled;
memory limits were 512 MiB for Inventory and 256 MiB for PostgreSQL. Each run
started with stock 100 and ended with exactly 100 reserved and 0 available.
`201` denotes successful reservations; `409` denotes insufficient stock.

| Workers | Requests | Outcomes | RPS | p50 | p95 | p99 |
| ---: | ---: | --- | ---: | ---: | ---: | ---: |
| 10 | 100 | 100 x 201, 0 x 409 | 179.48 | 30.51 ms | 125.40 ms | 175.12 ms |
| 25 | 500 | 100 x 201, 400 x 409 | 456.10 | 38.34 ms | 122.09 ms | 127.39 ms |
| 50 | 500 | 100 x 201, 400 x 409 | 494.73 | 73.81 ms | 216.51 ms | 231.00 ms |
| 100 | 100 | 100 x 201, 0 x 409 | 186.30 | 292.97 ms | 490.36 ms | 511.82 ms |
| 200 | 1,000 | 100 x 201, 900 x 409 | 457.03 | 225.88 ms | 614.68 ms | 689.81 ms |

These are local, direct-service measurements from a Python standard-library
concurrent client, not k6. They exclude the Gateway, Checkout, Kafka, and
downstream services. The first three stages ran with Kafka listeners disabled
and 512/256 MiB Inventory/PostgreSQL limits. The last two were a separate
burst profile with Kafka enabled and 384/192 MiB limits. The bounded worker
counts are not equivalent to 1,000 or 10,000 simultaneous end users.

### k6 dashboard run

The k6 runner targeted Inventory directly with Kafka listeners disabled. The
70-second profile ramped to 50 VUs, against fresh stock of 100, with 512 MiB
and 256 MiB memory limits for Inventory and PostgreSQL respectively. The
dashboard was available at `http://localhost:5665` during the run.

| Iterations | Stock outcomes | HTTP requests/sec | p50 | p95 | Max latency |
| ---: | --- | ---: | ---: | ---: | ---: |
| 187,621 | 100 success; 187,521 expected rejection | 2,670.9 | 8.34 ms | 21.40 ms | 166.96 ms |

HTTP request failures, unexpected response rate, and inventory invariant
failures were all zero; the final conservation check passed. k6 did not report
p99 in this run. This result is a local 50-VU Inventory-only measurement.

### k6 synchronized 1,000-VU contention run

The one-shot profile held all 1,000 VUs behind a synchronization pause, then
sent one reservation each against the live Inventory service in the bounded
saga test stack. Fresh stock was 100; Kafka was running, but the requests
targeted Inventory directly and did not invoke Checkout. The run lasted 9.1
seconds including synchronization; the dashboard responded during the run.
The latest exported HTML is
[tests/k6/reports/inventory-spike.html](./tests/k6/reports/inventory-spike.html)
(generated locally and git-ignored).

| VUs | Iterations | Stock outcomes | HTTP requests/sec | p50 | p95 | p99 | Max |
| ---: | ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 1,000 | 100 success; 900 expected rejection | 80.38 | 2.41 s | 2.79 s | 2.87 s | 3.18 s |

HTTP request failures, unexpected responses, and inventory invariant failures
were zero; the final stock conservation check passed. This is a synchronized
one-request-per-VU contention result, not a sustained 1,000-VU throughput
measurement or a full-system capacity claim.

### Live checkout saga smoke

Using a resource-capped Compose project with the Product, Cart, Checkout,
Inventory, Order, Payment, and Kafka containers:

| Scenario | Result | Verified state |
| --- | --- | --- |
| Approved checkout | **PASS** | Checkout `COMPLETED`; order and payment IDs present; stock moved from 5 to on-hand 4, reserved 0, available 4; cart empty. |
| Declined payment | **PASS** | Checkout `PAYMENT_FAILED`; order/payment IDs present; all stock released, with on-hand restored and reserved 0. |
| Insufficient stock | **PASS** | Checkout `FAILED`; no order/payment IDs; stock unchanged and no reservation left behind. |

These are single-checkout saga checks through the Checkout API using a test
`X-User-Id`. The API Gateway, JWT authentication, multi-user retries, and load
through the full saga were not exercised.

## Next benchmark stages

The remaining high-value work is a sustained 1,000-VU load through the Gateway
and full Checkout saga, plus broader CPU/memory, database lock/connection,
Kafka lag, and trace measurements. The current 1,000-VU result is a one-shot
Inventory reservation contention test, not that broader workload. Current
results do not support a 10,000-user capacity claim.
