# CommerceFlow

Portfolio project by Sanjeev Kumar. CommerceFlow is a small online shop built as a set of Java services. A customer can register, browse a catalog, keep a cart, and check out. Checkout is a distributed transaction: the order is accepted immediately, stock is reserved, a simulated payment runs, and the order is either confirmed or cancelled with the stock put back.

There is no public deployment in this repository. The Render blueprint is a starting point for a host that offers one web process, Postgres, and Redis. It has not been measured here.

## Problem

A shop cannot safely take payment in one database while stock lives in another. If payment fails after stock was already decremented, the catalog is wrong. If stock is decremented only after payment, two customers can buy the last item. CommerceFlow is one implementation of that problem: several services, each with its own data, agreeing on one checkout result.

## What it does

- Register and log in. Passwords are hashed with BCrypt. The API issues a 15-minute HS256 JWT (`CUSTOMER` or `ADMIN`).
- Browse, create, update, and soft-delete products. Catalog reads are cached in Redis and dropped after a change commits.
- Keep a cart in Redis. Adding a line cannot push that product past 1000 units, including when two adds overlap.
- Check out with an `Idempotency-Key`. The order service returns `202 Accepted` after it stores the order and an outbox row in one database transaction.
- Run the checkout saga. Inventory reserves every line or rejects the basket. Payment then simulates `SUCCESS`, `DECLINE`, or `CANCEL`. A decline or cancel releases the reservation and cancels the order.
- Search the catalog in Elasticsearch, and read an order notification feed.
- Open a storefront at `/`, plus Prometheus metrics and a Grafana dashboard in the full Compose stack.

Payment is a simulator. It does not call a card processor.

## How the saga is delivered

The browser talks only to the API gateway on port 8080. The gateway checks the JWT, applies a Redis token bucket, and forwards the call. Auth, catalog, inventory, orders, payments, search, and notifications are separate Spring Boot services. Each one owns a Postgres database.

The order service does not update the other databases in the checkout request. A relay publishes the outbox to Kafka. Consumers record event ids, so a second delivery of the same event is ignored. That is at-least-once delivery with an idempotent inbox, not an exactly-once transaction across services. A consumer that still fails after four retries goes to that service's dead-letter topic (`commerce.events.<service>.DLT`).

With Kafka turned off, the same outbox rows are delivered in-process. The single-process `cloud-service` uses that path. Search stays on the Compose stack, because that process does not start Elasticsearch.

```text
                                  ┌───────────────────────────────┐
                                  │   Web Storefront / Client     │
                                  └──────────────┬────────────────┘
                                                 │
                                                 ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                 API Gateway (:8080)                                    │
│       • Path-based Routing      • Token-Bucket Rate Limiter (Redis)      • JWT        │
└──────┬─────────────┬─────────────┬─────────────┬─────────────┬────────────┬────────────┘
       │             │             │             │             │            │
       ▼             ▼             ▼             ▼             ▼            ▼
┌────────────┐┌────────────┐┌────────────┐┌────────────┐┌───────────┐┌────────────┐
│Auth Service││  Product   ││ Inventory  ││   Order    ││  Payment  ││   Search   │
│   (:8081)  ││   (:8082)  ││   (:8083)  ││   (:8084)  ││  (:8085)  ││   (:8086)  │
│PostgreSQL 1││PostgreSQL 2││PostgreSQL 3││PostgreSQL 4││PostgreSQL5││PostgreSQL 6│
└────────────┘└────────────┘└──────┬─────┘└──────┬─────┘└─────┬─────┘└────────────┘
                                   │             │            │
                      Transactional Outbox ──▶ Kafka ◀────────┘
                                      (commerce.events)
```

Notification service is `:8087` with its own Postgres database. It is omitted from the drawing so the checkout path stays readable.

## Tech stack

| Piece | Used for |
|---|---|
| Java 21, Spring Boot 3.4.5, Spring Cloud 2024.0.1 | Services, gateway, security |
| PostgreSQL 16, Flyway | One database per service, schema migrations |
| Kafka 3.9.1 | Checkout and catalog events |
| Redis 7 | Cart, product cache, gateway rate limit |
| Elasticsearch 8.14.3 | Catalog search |
| springdoc OpenAPI 2.8.6 | Swagger UI on each business service |
| Micrometer, Prometheus, Grafana | Metrics and one provisioned dashboard |
| JUnit 5, Mockito | Unit tests |
| Docker Compose | Local infrastructure and service containers |
| GitHub Actions | Unit tests on every push and pull request |

## Run it locally

You need Docker with Compose, or JDK 21 and Maven 3.9 if you only want the unit tests.

### 1. Environment

Compose will not start until `POSTGRES_PASSWORD` and `JWT_SECRET` are set. Copy the example and replace the JWT before you use the stack on any machine that is not yours. The example values are local placeholders, not production secrets.

```bash
cp .env.example .env
```

`JWT_SECRET` must be at least 32 bytes. `ADMIN_EMAIL` and `ADMIN_PASSWORD` are optional. Leave both blank to skip the bootstrap admin. When set, the password must be at least 12 characters. The example admin is `admin@example.com` / `change-this-admin-password`.

Generate a secret with:

```bash
openssl rand -hex 32
```

### 2. Start the stack

The dev file uses one Postgres server with a database per service. It is the smaller local option. The full file uses a separate Postgres server per service and also starts Prometheus and Grafana.

```bash
docker compose -f docker-compose.dev.yml up -d --build --wait --wait-timeout 300
```

```bash
docker compose up -d --build --wait --wait-timeout 300
```

`make dev` and `make up` run those same commands, then the health script. `make down` stops the containers. `make clean` also deletes volumes.

### 3. Open the storefront

[http://localhost:8080](http://localhost:8080)

Register a customer, or use the one-click test customer on the page. Browse the catalog, add a cart line, choose `SUCCESS`, `DECLINE`, or `CANCEL`, and check out. The page polls the order until it is `CONFIRMED` or `CANCELLED`.

The example admin can create products and restock them after you sign in with the password from `.env`.

### 4. API docs

Each business service serves Swagger UI. These ports are the service ports, not the gateway:

| Service | Swagger UI |
|---|---|
| Auth | http://localhost:8081/swagger-ui/index.html |
| Catalog | http://localhost:8082/swagger-ui/index.html |
| Inventory | http://localhost:8083/swagger-ui/index.html |
| Orders and cart | http://localhost:8084/swagger-ui/index.html |
| Payments | http://localhost:8085/swagger-ui/index.html |
| Search | http://localhost:8086/swagger-ui/index.html |
| Notifications | http://localhost:8087/swagger-ui/index.html |

A request collection for the VS Code REST Client or the IntelliJ HTTP Client is in [`commerceflow.http`](commerceflow.http). Its admin password matches `.env.example`.

## Ports

| Component | Port | Purpose |
|---|---|---|
| Storefront and API gateway | `8080` | http://localhost:8080 |
| Auth | `8081` | Register, login, `GET /api/auth/me` |
| Catalog | `8082` | Product CRUD and Redis cache |
| Inventory | `8083` | Reserve, release, commit, restock |
| Orders | `8084` | Saga, outbox, cart |
| Payments | `8085` | `SUCCESS`, `DECLINE`, `CANCEL` simulator |
| Search | `8086` | Elasticsearch projection |
| Notifications | `8087` | Order notification feed |
| Actuator | `9080`–`9087` | Readiness and Prometheus on the management port |
| Prometheus | `9091` | http://localhost:9091 (full Compose file only) |
| Grafana | `3000` | http://localhost:3000 (full Compose file only) |
| Elasticsearch | `9200` | Search engine |
| Redis | `6379` | Cart, cache, rate limit |
| Kafka | `29092` | Host bootstrap (`kafka:9092` inside Compose) |

## API

Send every call through the gateway at `http://localhost:8080` unless you are opening Swagger on a service port.

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register a customer |
| `POST` | `/api/auth/login` | Public | Returns a bearer token |
| `GET` | `/api/auth/me` | Customer or admin | Current user |
| `GET` | `/api/products` | Public | Page of products (`content`, `page`, `size`, `totalElements`) |
| `GET` | `/api/products/{id}` | Public | One active product |
| `POST` | `/api/products` | Admin | Create a product |
| `PUT` | `/api/products/{id}` | Admin | Update a product |
| `DELETE` | `/api/products/{id}` | Admin | Soft-delete a product |
| `GET` | `/api/inventory/{productId}` | Authenticated | Available and reserved units |
| `POST` | `/api/inventory/{id}/restock` | Admin | Add stock. Requires `Idempotency-Key` |
| `GET` | `/api/cart` | Customer | Redis cart |
| `POST` | `/api/cart/items` | Customer | Add or increase a line |
| `PUT` | `/api/cart/items/{productId}` | Customer | Set a line quantity |
| `DELETE` | `/api/cart/items/{productId}` | Customer | Remove a line |
| `POST` | `/api/cart/checkout` | Customer | Check out the cart. Returns `202` |
| `POST` | `/api/orders` | Customer | Check out a JSON basket. Returns `202` |
| `GET` | `/api/orders` | Customer | Page of the caller's orders |
| `GET` | `/api/orders/{id}` | Customer | One order, including saga state |
| `GET` | `/api/orders/admin` | Admin | Page of all orders. Optional `state` |
| `GET` | `/api/payments/orders/{id}` | Customer | Simulated payment, if one exists |
| `GET` | `/api/search` | Public | `q`, `category`, `minPrice`, `maxPrice` |
| `GET` | `/api/notifications` | Customer | Notification feed |

Catalog and order lists both return:

```json
{ "content": [], "page": 0, "size": 20, "totalElements": 0 }
```

`page` is zero-based. `size` is from 1 to 100.

Checkout example:

```http
POST /api/orders HTTP/1.1
Host: localhost:8080
Authorization: Bearer <token>
Idempotency-Key: 6f1c0c3e-3d2a-4e4b-9c1a-0b7e2a9d4f11
Content-Type: application/json

{
  "paymentMode": "SUCCESS",
  "items": [{ "productId": "11111111-1111-1111-1111-111111111111", "quantity": 1 }]
}
```

The response is `202 Accepted` with a `Location` of `/api/orders/{id}`. Poll that URL. `CONFIRMED` and `CANCELLED` are terminal. Reusing the same key with the same body returns the original order. Reusing it with a different body returns `409`.

```text
Customer                     Order Service        Inventory Service     Payment Service
   │                               │                     │                     │
   │─── POST /api/orders ─────────▶│                     │                     │
   │    (Idempotency-Key)          │                     │                     │
   │◀── 202 Accepted ──────────────│                     │                     │
   │                               ├── ORDER_CREATED ───▶│                     │
   │                               │                     ├── (Lock & Reserve)  │
   │                               │◀── INVENTORY_RES ───┤                     │
   │                               ├── PAYMENT_REQ ───────────────────────────▶│
   │                               │                                           ├── (Simulator)
   │                               │◀── PAYMENT_COMPLETED ─────────────────────┤
   │                               ├── ORDER_CONFIRMED ─▶│                     │
   │                               │                     ├── (Commit stock)    │
   ▼                               ▼                                           ▼
CONFIRMED                         PAYMENT_FAILED or INVENTORY_REJECTED
                                  releases stock and ends CANCELLED
```

The gateway allows 40 API requests per minute and 10 auth requests per minute, with a burst of that size. In Compose the bucket is keyed by the TCP client. Behind a proxy, set `TRUST_FORWARDED=true` so the bucket uses `X-Forwarded-For`. Leave it false when clients connect directly, or a caller can choose a new bucket by sending that header. The single-process demo turns it on because that process is meant to sit behind a host proxy.

## Tests

Unit tests do not need Docker:

```bash
mvn -B -ntp verify -DskipITs
```

On December 4, 2026 that command passed 38 unit tests with JDK 21.0.13 and Maven 3.8.7. The Compose integration suite was not run for this change.

`make test` runs the same command. GitHub Actions runs it on every push and pull request (`.github/workflows/verify.yml`).

The black-box suite in `integration-tests` talks to a running gateway. It is not part of the default verify run. Start the dev stack, export the same `ADMIN_EMAIL` and `ADMIN_PASSWORD` you used for Compose, then:

```bash
mvn -B -ntp -pl integration-tests verify
```

Actions can run that suite too. Use **Run workflow** on "Verify commerce". That job builds the dev Compose stack, then the integration module. It is manual because it needs Docker and several services. This change did not execute that stack.

`docs/verification.md` records an earlier run of the integration cases and the unit-test run for this change.

## Optional single-process host

`cloud-service` starts the gateway, auth, catalog, inventory, orders, payments, and notifications in one JVM. Checkout events stay in-process. Search is not started. `render.yaml` describes one web service, one Postgres database, and one Key Value instance, all on the free plan in Oregon. `JWT_SECRET` and `ADMIN_PASSWORD` are generated by the host and are not stored in git. `ADMIN_EMAIL` is `admin@example.com`.

This repository does not contain a live URL, and this change did not deploy the blueprint. If you apply it:

1. Sign in to the host and apply `render.yaml` to this repository.
2. Wait for the Docker build. The image listens on `PORT` and serves `/` and `/health`.
3. Copy `ADMIN_PASSWORD` from the service environment. Render generates it when the service is first created. Sign in as `admin@example.com` with that value. The catalog is seeded on first boot when both admin variables are set. The bootstrap inserts the admin only when that email is not already registered, so it does not reset a password that is already in the database.
4. Leave `TRUST_FORWARDED` at `true` on that host so customers do not share one rate-limit bucket.

A free web service on that host is small, sleeps when idle, and cannot call other private services. That is why the blueprint is one process. The free database also expires; the blueprint does not renew it. Search returns 503 there because Elasticsearch is not part of the process.

## Limitations

- Payment cannot take a real charge. `SUCCESS`, `DECLINE`, and `CANCEL` are inputs to the saga.
- Delivery is at-least-once. The inbox ignores an event id it has already applied. It does not provide a cross-service exactly-once guarantee.
- The order prices the catalog before it opens its database transaction. A product price can change between that read and the insert.
- If Redis fails after the order commits and before the cart key is deleted, the cart can still hold those lines. Repeating the same `Idempotency-Key` does not create a second order. A new key would.
- A missing catalog product is shown as unavailable. A catalog outage fails the cart read instead of pricing the line at zero.
- The storefront order list shows the first page and the total. It does not yet offer further pages.
- Search, Prometheus, and Grafana are part of Compose only.
- Gateway CORS reflects any origin and allows credentialed browser calls. That matches a local demo with separate frontends. A public deployment should restrict the origin list.
- Actuator ports published by Compose are not authenticated.
- The full Compose file is the one that shows separate databases, dead-letter topics, and Grafana. Prefer the dev file when memory is tight.

## Further work

- A real payment provider, with the simulator kept behind an interface for tests.
- A CORS allowlist from the environment.
- Storefront controls for order pages after the first one.
- Search inside the single-process demo, or an explicit disabled response that does not look like an outage.
- A hosted URL only after a real deploy, with the generated admin password rotated if it was ever shared.

Operations notes for dead letters, a search rebuild, and dependency outages are in [`docs/operations.md`](docs/operations.md).
