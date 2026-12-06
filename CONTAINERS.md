# Local container stack

The root `docker-compose.yml` builds each Spring Boot service as a multi-stage
Java 25 image and starts the
services with their own databases, Kafka, Elasticsearch, and a shared internal
Docker network. Only the API Gateway and Kafka host listener are published.
Service containers run as a non-root user and load secrets from runtime
environment variables.

The CDC service tails MongoDB product change streams and publishes
Debezium-compatible records to Kafka for Search Service. The MongoDB product
database runs as a single-node replica set because MongoDB change streams
require a replica set. CDC offsets are stored in the product database and only
advance after Kafka acknowledges an event.

## Setup

1. Copy `.env.docker.example` to `.env.docker`.
2. Replace every `REPLACE_...` value with local development credentials.
   Generate `JWT_SECRET` with `openssl rand -base64 32`; this same value and
   issuer are used by User Service, the Gateway, and Notification Service.
3. Build and start one image at a time:

   ```sh
   docker compose --env-file .env.docker build user-svc
   docker compose --env-file .env.docker up -d user-db user-svc
   docker compose --env-file .env.docker ps
   ```

   For CDC, start Kafka and the MongoDB product database before building and
   starting `cdc-svc`; Compose initializes the MongoDB replica set through its
   health check. `search-svc` waits for CDC to become healthy.

4. Repeat for the remaining services, or pull the published service images and
   start the full stack:

   ```sh
   docker compose --env-file .env.docker pull
   docker compose --env-file .env.docker up -d
   ```

   To build the images from the checked-out source instead, use
   `docker compose --env-file .env.docker up -d --build`.

5. The gateway is available at `http://localhost:8080`. Kafka's host listener
   is `localhost:9092`; service containers use `kafka:29092`. Databases and
   Elasticsearch are intentionally not published to host ports.

The source Compose file builds `cdc-svc` from the repository. The share bundle
uses published images, so publish the new CDC image and updated Search image
before pulling and running the complete stack from that bundle.

`docker compose down` stops and removes the stack containers but retains
database volumes. To reset this disposable local stack, `docker compose down
-v` deletes its named volumes; do not run that unless the stack's data is
intentionally disposable.

## Container image validation

Each Dockerfile verifies or packages the service, then copies the executable
JAR into a Java 25 JRE image. Product, Payment, and Order image builds package
without running tests because their application-context tests require external
databases that are unavailable during an isolated image build. Run those
database-backed tests separately against their matching databases before
release. Images include an HTTP health check against
`/actuator/health`. User Service exposes only health and info actuator endpoints
without authentication; all user and application routes remain protected as
before.

For checkout end-to-end testing, create a user through the gateway, log in,
create a product, seed inventory through the gateway, add it to the cart, and
exercise checkout with `APPROVE`, `DECLINE`, and a quantity greater than stock.
