# API Gateway

The gateway listens on port `8080`, validates JWTs, applies an in-memory
per-user/per-client-IP token bucket, and proxies requests to the existing
services. Service URL environment variables can be used to replace local
defaults when running in containers.

## Routes

All externally exposed routes use the `/api/v1/...` prefix.

| Prefix | Service |
| --- | --- |
| `/api/v1/users/**` | User Service |
| `/api/v1/products/**` | Product Service |
| `/api/v1/inventory/**` | Inventory Service |
| `/api/v1/search/**` | Search Service |
| `/api/v1/cart/**` | Cart Service |
| `/api/v1/checkouts/**` | Checkout Service |
| `/api/v1/orders/**` | Order Service |
| `/api/v1/payments/**` | Payment Service |
| `/api/v1/notifications/**` | Notification Service |

Signup and login, product `GET`s, and search `GET`s are public. Other routes
require an HS256 JWT with the configured issuer. Set `JWT_SECRET` to the same
Base64-encoded secret (at least 32 bytes) as User Service and `JWT_ISSUER` to
the same issuer. For authenticated requests, the gateway overwrites
`X-User-Id` with the verified numeric JWT subject before forwarding; a
client-supplied identity header is never trusted.

The default limit is a burst of 120 requests, replenished at 2 requests per
second per authenticated user or unauthenticated client IP. This limiter is
local to one gateway process; use a shared Redis-backed limiter before running
multiple gateway replicas. The gateway uses the network peer address for
unauthenticated requests and deliberately does not trust client-supplied
`X-Forwarded-For`.

## Run and test

Set `JWT_SECRET` and `JWT_ISSUER`, configure `*_SERVICE_URL` values if the
services are not on localhost, and run `./mvnw spring-boot:run`. Run
`./mvnw test` for gateway forwarding, JWT identity propagation, and rate
limiting tests.

Keep the service ports reachable only from trusted internal networks in a
deployed environment; the gateway cannot protect a backend that is exposed
directly to untrusted clients.
