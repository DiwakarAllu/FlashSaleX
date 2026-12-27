# Inventory load test with k6

This isolated Compose profile runs only PostgreSQL, Inventory Service, and k6.
It does not start Kafka or the rest of FlashSaleX. PostgreSQL uses trust
authentication only on the private test network; do not reuse this Compose
configuration for a shared or production environment.

## Run the dashboard

Build and start the test database and Inventory Service:

```sh
docker compose -p flashsalex-k6 -f docker-compose.k6.yml up -d --build inventory-svc
```

In another terminal, run k6 with the live web dashboard:

```sh
docker compose -p flashsalex-k6 -f docker-compose.k6.yml --profile loadtest run --rm --service-ports k6
```

Open [http://localhost:5665](http://localhost:5665) while the test is running.
The default profile ramps from 10 to 25 virtual users, then spikes to 50. Stock
defaults to 100. Each run seeds a fresh product ID, classifies `201` as a
successful reservation and `409` as expected sold-out behavior, and checks the
final inventory conservation invariant.

For a bounded contention check where each VU submits exactly one reservation
instead of looping, with a five-second synchronization pause before the
reservation burst, run:

```sh
ONE_SHOT=true SPIKE_VUS=1000 K6_MEM_LIMIT=512m docker compose -p flashsalex-k6 -f docker-compose.k6.yml --profile loadtest run --rm --service-ports k6
```

This tests 1,000 simultaneous reservation attempts against the direct
Inventory API; it is not a 1,000-user checkout-saga test.

The HTML report is exported to `tests/k6/reports/inventory-spike.html`. To
change stock or the spike target:

```sh
STOCK=100 SPIKE_VUS=100 docker compose -p flashsalex-k6 -f docker-compose.k6.yml --profile loadtest run --rm --service-ports k6
```

Increase virtual users gradually and monitor both the k6 dashboard and
container/database resources. The Compose runner is memory-capped for local
testing; a 1,000-VU run needs a suitably sized load generator and a dedicated
target environment. If the host account is not UID/GID 1000, set `K6_UID` and
`K6_GID` to the values used by the owner of the reports directory. This profile
targets Inventory directly, not the Gateway or the complete checkout saga.

Stop and remove only this test stack when done:

```sh
docker compose -p flashsalex-k6 -f docker-compose.k6.yml down --volumes --remove-orphans
```
