# FlashSaleX

FlashSaleX is a containerized, microservices-based e-commerce backend built
with independently deployable Spring Boot services. It demonstrates product
catalog and search, cart and checkout, inventory reservation, payment and
order workflows, and event-driven notifications.

This repository is also a system-design and implementation case study: it
shows how service boundaries, data ownership, synchronous APIs, asynchronous
workflows, and operational packaging fit together in a runnable application.
The design notes below describe what is implemented and call out deliberate
trade-offs rather than claiming production scale or unmeasured performance.

## Architecture

```mermaid
flowchart LR
    Client[Web or API client] --> Gateway[API Gateway<br/>JWT validation and rate limiting]

    Gateway --> User[User Service]
    Gateway --> Product[Product Service]
    Gateway --> Search[Search Service]
    Gateway --> Cart[Cart Service]
    Gateway --> Inventory[Inventory Service]
    Gateway --> Checkout[Checkout Service]
    Gateway --> Order[Order Service]
    Gateway --> Payment[Payment Service]
    Gateway --> Notification[Notification Service]

    User --> UserDB[(MySQL<br/>users)]
    Product --> ProductDB[(MongoDB replica set<br/>product catalog)]
    Cart --> CartDB[(PostgreSQL<br/>carts)]
    Inventory --> InventoryDB[(PostgreSQL<br/>stock and reservations)]
    Checkout --> CheckoutDB[(MySQL<br/>checkout state)]
    Order --> OrderDB[(MySQL<br/>orders)]
    Payment --> PaymentDB[(PostgreSQL<br/>payments)]
    Notification --> NotificationDB[(PostgreSQL<br/>notification records)]

    ProductDB -. product change stream .-> CDC[CDC Service]
    CDC -- product CDC topic --> Kafka[(Kafka)]
    Kafka -- product CDC topic --> Search
    Search --> Elasticsearch[(Elasticsearch<br/>search index)]

    Checkout <-->|cart and product details| Cart
    Checkout <-->|cart and product details| Product
    Checkout -- checkout and saga events --> Kafka
    Kafka <--> Inventory
    Kafka <--> Payment
    Kafka <--> Order
    Kafka -- order and payment events --> Notification
```

The API Gateway is the public entry point (`http://localhost:8080`). It
validates JWTs, applies a per-user or per-client-IP rate limit, and forwards
requests to the backend services. In the current implementation, that rate
limit is in-memory and therefore local to one gateway instance.

Checkout fetches cart and product details synchronously, records an
idempotent checkout, then coordinates inventory reservation, order creation,
payment, and inventory finalization asynchronously over Kafka. Inventory is
the source of truth for stock; Product Service does not store stock quantities.
Product changes take a separate CDC path: MongoDB change streams are published
to Kafka and consumed by Search Service to update Elasticsearch. The MongoDB
product database must run as a replica set for change streams.

## Services

| Service | Responsibility | Storage / messaging |
| --- | --- | --- |
| API Gateway | Public routing, JWT validation, request rate limiting | HTTP |
| User Service | Signup, login, profiles, and addresses | MySQL |
| Product Service | Product catalog and soft deletes | MongoDB |
| CDC Service | Product snapshots and MongoDB change-stream publishing | MongoDB, Kafka |
| Search Service | Product search and CDC event indexing | Elasticsearch, Kafka |
| Cart Service | User shopping carts | PostgreSQL |
| Checkout Service | Idempotent checkout and saga coordination | MySQL, Kafka |
| Inventory Service | Stock and inventory reservations | PostgreSQL, Kafka |
| Payment Service | Simulated payments and idempotent mock refunds | PostgreSQL, Kafka |
| Order Service | Order creation, payment updates, and refund status | MySQL, Kafka |
| Notification Service | Records order and payment notifications | PostgreSQL, Kafka |

## Technology

| Area | Technologies |
| --- | --- |
| Services | Java 25, Spring Boot |
| Synchronous APIs | REST, Spring Security, JWT |
| Event streaming | Apache Kafka |
| Catalog and CDC | MongoDB Change Streams, MongoDB replica set |
| Search | Elasticsearch |
| Persistence | MySQL, PostgreSQL, MongoDB |
| Local deployment | Docker, Docker Compose |

## Run the published Docker images

The service images are published under the
[DiwakarAllu Docker Hub namespace](https://hub.docker.com/u/diwakarallu).
Developers can run the application without building the Java services locally;
Docker Compose pulls the published `v1` images and the required infrastructure
images.

Requirements: Docker Engine and the Docker Compose plugin.

1. Prepare local-only credentials:

   ```sh
   cp .env.docker.example .env.docker
   ```

   Replace the placeholder values. Generate a Base64-encoded JWT secret with
   `openssl rand -base64 32`. Use the same `JWT_SECRET` and `JWT_ISSUER` for
   User Service, the API Gateway, and Notification Service. Do not commit or
   share `.env.docker`.

2. Pull the published images and start the complete stack:

   ```sh
   docker compose --env-file .env.docker pull
   docker compose --env-file .env.docker up -d
   docker compose --env-file .env.docker ps
   ```

   To build service images from the checked-out source instead:

   ```sh
   docker compose --env-file .env.docker up -d --build
   ```

3. Use the API at `http://localhost:8080`. Only the gateway and Kafka host
   listener (`localhost:9092`) are published; databases and internal services
   are kept on the Compose network.

Stop the containers while preserving data with:

```sh
docker compose --env-file .env.docker down
```

The named volumes preserve database and Kafka data. `docker compose down -v`
also deletes those volumes; use it only when you intend to discard that data.

For the shareable preconfigured bundle, see [docker-share/README.md](./docker-share/README.md).
More details on container setup and validation are in [CONTAINERS.md](./CONTAINERS.md).

## API entry points

All routes are accessed through the gateway.

| Prefix | Service |
| --- | --- |
| `/api/v1/users/**` | User Service |
| `/api/v1/products/**` | Product Service |
| `/api/v1/search/**` | Search Service |
| `/api/v1/cart/**` | Cart Service |
| `/api/v1/inventory/**` | Inventory Service |
| `/api/v1/checkouts/**` | Checkout Service |
| `/api/v1/orders/**` | Order Service |
| `/api/v1/payments/**` | Payment Service |
| `/api/v1/notifications/**` | Notification Service |

Signup and login, product reads, and search reads are public. Other routes
require a valid JWT. Checkout requests require an `Idempotency-Key` header.
See each service's README for its detailed endpoints and payloads.

All externally exposed service routes use the `/api/v1/...` prefix. This is a
breaking change from earlier versions that exposed User, Cart, and Search
under `/users`, `/cart`, and `/search`; update older clients to use the
versioned routes.

## Engineering highlights

- **Bounded service ownership:** User, Product, Cart, Checkout, Inventory,
  Payment, Order, and Notification each own a separate datastore. Inventory is
  the source of truth for stock rather than duplicating quantities in catalog
  documents.
- **Asynchronous checkout workflow:** Checkout persists an idempotency key and
  coordinates inventory reservation, order creation, payment, and reservation
  finalization over Kafka. This reduces synchronous coupling across the
  transaction workflow. It durably retries inventory-finalization commands;
  after an explicit finalization failure it requests an idempotent simulated
  payment refund and inventory release. It marks the checkout compensated only
  after both results are confirmed, and exposes unresolved cases as
  `RECONCILIATION_REQUIRED`. This is a mock refund flow, not a payment-provider
  integration or a distributed ACID transaction.
- **Product CDC and search projection:** CDC captures MongoDB change streams
  and startup snapshots, publishes Kafka events, and persists acknowledged
  resume tokens. Search consumes those events to maintain Elasticsearch;
  soft-deleted products are removed from the index.
- **Identity propagation at the edge:** The API Gateway validates HS256 JWTs
  and derives the forwarded user identity from the verified token rather than
  trusting a client-supplied identity header.
- **Container-first development:** Dockerfiles build Java services into
  non-root runtime images with health checks. Compose wires service
  dependencies, databases, Kafka, Elasticsearch, and persistent volumes.

## Development and testing

Each service is an independent Maven project using Java 25. Run verification
from an individual service directory:

```sh
cd cdc-svc
./mvnw --batch-mode verify
```

Repeat with the relevant service directory to verify another service. The
Docker Compose stack provides an integration environment for cross-service
flows. For container checks and test scenarios, see
[CONTAINERS.md](./CONTAINERS.md).

Concurrency and performance test status, evidence, and remaining gaps are
tracked in [TESTING_REPORT.md](./TESTING_REPORT.md).
For a local k6 Inventory load profile with a live dashboard and HTML export,
see [tests/k6/README.md](./tests/k6/README.md).

## Current scope

Payment outcomes are simulated; no external payment provider is integrated.
Product image URLs are catalog data only (there is no upload/object-storage
pipeline), and review/rating and carrier-shipping integrations are not part of
the current implementation. Redis is not required by the current services;
the gateway rate limiter is process-local, so a shared Redis-backed limiter
would be needed before horizontally scaling gateway instances with a
consistent global rate limit.
