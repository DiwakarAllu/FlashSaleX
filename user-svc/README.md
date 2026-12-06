# User Service

Spring Boot service for customer registration, authentication, profile data,
and delivery addresses. MySQL stores users and addresses; passwords are stored
as BCrypt hashes. Protected endpoints accept an HS256 JWT in the
`Authorization: Bearer <token>` header. Configure the API Gateway with the same
JWT secret and issuer so it can validate the service's tokens.

## Run locally

Requirements: Java 25 and Docker Compose.

1. Copy `.env.example` to `.env`.
2. Set `DB_PASSWORD` and `MYSQL_ROOT_PASSWORD`, then set `JWT_SECRET` to a
   Base64-encoded random secret containing at least 32 bytes (for example,
   generate one with `openssl rand -base64 32`).
3. Start MySQL with `docker compose up -d`.
4. Start the API with `./mvnw spring-boot:run`.

The API listens on `http://localhost:9001`. Database schema updates are
managed by Hibernate for this starter service.

## Run as a container

Build the image from this directory with `docker build -t flashsalex/user-svc:local .`.
The multi-stage build runs the Maven verification phase and copies only the
packaged application into a non-root Java runtime image. Pass database and JWT
settings at runtime; do not copy `.env` into the image:

```sh
docker run --rm --name flashsalex-user-svc \
  --network host \
  --env-file .env \
  -e DB_HOST=localhost \
  -e DB_PORT=3306 \
  -p 9001:9001 \
  flashsalex/user-svc:local
```

`--network host` is a convenient Linux smoke-test option for the existing
host-published MySQL container. In the shared application Compose network,
use `DB_HOST=user-mysql` and `DB_PORT=3306` instead; do not use host networking.

## API

All endpoints are relative to the versioned `/api/v1` API base path.

| Method | Path | Purpose | Authentication |
| --- | --- | --- | --- |
| `POST` | `/api/v1/users/signup` | Register a user | Public |
| `POST` | `/api/v1/users/login` | Validate credentials and return an access token | Public |
| `GET` | `/api/v1/users/profile` | Get the authenticated user's profile | Bearer token |
| `PUT` | `/api/v1/users/profile` | Update the authenticated user's name and email | Bearer token |
| `POST` | `/api/v1/users/addresses` | Add an address to the authenticated user | Bearer token |
| `GET` | `/api/v1/users/addresses` | List the authenticated user's addresses | Bearer token |
| `PUT` | `/api/v1/users/addresses/{id}` | Update an address owned by the authenticated user | Bearer token |
| `DELETE` | `/api/v1/users/addresses/{id}` | Delete an address owned by the authenticated user | Bearer token |

Signup request:

```json
{
  "name": "Ada Lovelace",
  "email": "ada@example.com",
  "password": "a-long-unique-password"
}
```

Passwords must contain at least 12 characters; BCrypt's 72-byte input limit
also applies.

Login returns `accessToken`, `tokenType`, and `expiresIn` (seconds). The token
subject is the user ID; profile and address ownership are always derived from
the validated token, never from a client-supplied user ID. Email addresses are
stored in lowercase, and duplicate registration returns `409 Conflict`.

## Tests

Run `./mvnw test`. Tests use an in-memory H2 database and do not require MySQL.
