# Tomato Live — Order Dispatch & Live Tracking Backend

Production-minded backend for **Tomato Live**, designed to handle **~50,000 food orders per day** in a single city with PostgreSQL-enforced concurrency guarantees, transactional outbox + RabbitMQ async dispatch, Redis GEO rider tracking, multi-instance SSE tracking, signed payment webhooks, and grounded AI support.

---

## Architecture Overview

```mermaid
flowchart LR
    C[Customer Client] -->|REST + JWT| API[Order & Support API]
    R[Restaurant Client] -->|REST + JWT| API
    D[Rider App] -->|GPS ping ~5s| LOC[Rider Location Service]
    D -->|Accept offer / Status| API
    PGW[Payment Provider] -->|HMAC-SHA256 Webhook| API
    C -->|SSE Stream| SSE[Realtime Tracking Gateway]

    API -->|ACID Tx + Outbox| PG[(PostgreSQL 16)]
    LOC -->|GEOADD + Heartbeat ZSET| RD[(Redis 7)]
    PG -->|Outbox Relay SKIP LOCKED| MQ[(RabbitMQ 3.13)]
    MQ -->|Async Jobs + DLQ| WRK[Dispatch Worker]
    WRK -->|GEOSEARCH + Heartbeat Check| RD
    WRK -->|FOR UPDATE / Offers / Reservations| PG
    API -->|After-Commit Event| RD
    LOC -->|Location + ETA Event| RD
    RD -->|Pub/Sub Fan-out| SSE
    SSE -->|Last-Event-ID Replay| PG
```

---

## Technology Stack

| Component | Technology |
| --- | --- |
| Language | Java 21 (LTS) |
| Framework | Spring Boot 3.3.4 |
| Build Tool | Maven |
| Database & Migrations | PostgreSQL 16 + Flyway (`ddl-auto: validate`) |
| Geospatial & Pub/Sub | Redis 7 (`GEO`, heartbeat `ZSET`, Pub/Sub) |
| Message Broker | RabbitMQ 3.13 (publisher confirms, manual ack, DLQ) |
| Auth | Spring Security + JWT (`jjwt 0.12.6`, HS256) |
| Real-Time Tracking | Server-Sent Events (SSE) with Redis Pub/Sub fan-out |
| API Docs | OpenAPI 3 / Swagger UI at `/docs` |
| Formatting & Quality | Spotless (Google Java Format), Maven Enforcer, `-Xlint` |
| Testing | JUnit 5, Mockito, Testcontainers (PostgreSQL, Redis, RabbitMQ) |
| Containers & CI | Docker, Docker Compose, GitHub Actions |

---

## Implemented API Contract

Swagger UI is exposed at **`/docs`** (OpenAPI JSON at `/v3/api-docs`).

| Method | Endpoint | Auth / Role | Summary |
| --- | --- | --- | --- |
| `POST` | `/api/orders` | `CUSTOMER` | Create order (starts `PAYMENT_PENDING`, server-calculated `BigDecimal` total, supports `Idempotency-Key`) |
| `GET` | `/api/orders/{id}` | Owner / assigned rider / `ADMIN` | Fetch order (`id`, `status`, `total` always included) |
| `POST` | `/api/orders/{id}/status` | Role-enforced | State machine transition (`409` illegal, `403` unauthorized); `READY` writes `ORDER_READY` outbox event |
| `GET` | `/api/orders/{id}/track` | Owning `CUSTOMER` / `ADMIN` | Authenticated SSE stream (snapshot, `Last-Event-ID` replay, status/location/ETA updates, heartbeats) |
| `POST` | `/api/riders/{id}/location` | Owning `RIDER` / `ADMIN` | Ingest GPS ping, reject out-of-order updates, update Redis GEO + heartbeat + estimated speed |
| `GET` | `/api/riders/{id}/offers` | Owning `RIDER` / `ADMIN` | Returns `{"offers": [{"offer_id": "...", "order_id": "..."}]}` (excludes expired offers) |
| `POST` | `/api/riders/{id}/offers/{offerId}/accept` | Owning `RIDER` / `ADMIN` | Atomic offer acceptance using PostgreSQL `NOW()` expiry check and lock ordering |
| `POST` | `/api/payments/webhook` | Raw-body HMAC-SHA256 | Verifies `X-Signature`, timestamp drift, exact amount, deduplicates `event_id`; moves `PAYMENT_PENDING -> PLACED` |
| `POST` | `/api/support/ask` | Owning `CUSTOMER` / `ADMIN` | Grounded AI support backed by explicit read-only tool allowlist & delay classifier |
| `POST` | `/api/eval/actors` | Feature-flagged | Persists riders/restaurants/customers and returns real JWTs (enabled only when `ENABLE_EVAL_ACTORS=true`) |

---

## Payment Webhook Signing Example

Header format: `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`

```bash
SECRET="your_webhook_secret"
TS=$(date +%s)
BODY='{"id":"evt_123","type":"payment.succeeded","data":{"order_id":"<ORDER_UUID>","amount":250.00}}'
SIG=$(printf '%s.%s' "$TS" "$BODY" | openssl dgst -sha256 -hmac "$SECRET" -hex | awk '{print $2}')

curl -X POST http://localhost:8080/api/payments/webhook \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=${TS},v1=${SIG}" \
  --data-raw "$BODY"
```

---

## SSE Event Contract (`GET /api/orders/{id}/track`)

- `snapshot` — Initial state (`id`, `status`, `total`, `assigned_rider_id`, `rider_location`, `eta`).
- `status_update` — Durable transition events with numeric `id:` (matches `order_events.id` for `Last-Event-ID` replay).
- `location_update` — Live rider position + Haversine/speed ETA (`available: false` when missing or stale > 60s).
- `: heartbeat` — Periodic keep-alive comment every `SSE_HEARTBEAT_MS` (default 15000ms).

---

## Local Setup & Execution

### Option A: Docker Compose

```bash
cp .env.example .env
# Set JWT_SECRET and PAYMENT_WEBHOOK_SECRET in .env (never commit .env).

# Start infrastructure + backend:
docker compose up --build
```

### Option B: macOS with Homebrew services (no Docker)

Run all commands from the project root with JDK 21.

```bash
# 1. Start PostgreSQL, Redis and RabbitMQ
brew services start postgresql@15
brew services start redis
brew services start rabbitmq

# 2. Create the database and user (first time only)
psql postgres -c "CREATE ROLE tomatolive LOGIN PASSWORD 'tomatolive';"
psql postgres -c "CREATE DATABASE tomatolive OWNER tomatolive;"

# 3. Set JDK 21 (Maven must not use a newer JDK: Mockito fails on Java 27)
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

# 4. Start the backend
export DATABASE_URL=jdbc:postgresql://localhost:5432/tomatolive
export DATABASE_USERNAME=tomatolive
export DATABASE_PASSWORD=tomatolive
export REDIS_URL=redis://localhost:6379
export RABBITMQ_URL=amqp://guest:guest@localhost:5672
export JWT_SECRET=local-dev-only-change-me-32-byte-secret-key
export PAYMENT_WEBHOOK_SECRET=local-webhook-secret
export ENABLE_EVAL_ACTORS=true
mvn -B spring-boot:run
```

Swagger UI: <http://localhost:8080/docs> — Health: <http://localhost:8080/actuator/health>

In another terminal, run the full end-to-end flow (order -> signed payment -> dispatch offer -> delivery -> support -> tracking):

```bash
python3 scripts/smoke_test.py
```

Keep `ENABLE_EVAL_ACTORS=true` only on your local machine. Set it to `false` in deployed environments.

### Build & Tests

```bash
# On macOS with multiple JDKs, point JAVA_HOME to JDK 21:
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home

mvn -B spotless:check
mvn -B test            # Fast unit tests (36 tests)
mvn -B verify          # Testcontainers integration & concurrency tests (*IT.java, requires Docker)
mvn -B -DskipTests package
```

### Load Simulator

```bash
# Evaluation scenario: 100 riders + 300 orders over 2 minutes
python3 scripts/load_simulator.py \
  --base-url http://localhost:8080 \
  --webhook-secret "$PAYMENT_WEBHOOK_SECRET" \
  --menu-item-id "<SEEDED_MENU_ITEM_UUID>" \
  --riders 100 --orders 300 --duration-seconds 120 \
  --output-json reports/sim-eval.json
```

> **Simulator Results:** Not yet executed on this host because Docker daemon was stopped locally during implementation. Run the command above against a live Docker Compose stack to capture actual measured P50/P95/P99 latency, throughput, duplicate assignment, and capacity metrics — no synthetic numbers are reported here.

---

## Documentation

- [Architecture Decisions (ADRs)](docs/architecture/decisions.md)
- [Data Model Reference](docs/architecture/data-model.md)
- [Dispatch & Concurrency Design](docs/architecture/dispatch.md)
- [Technical Interview Preparation Guide](docs/interview-prep.md)
