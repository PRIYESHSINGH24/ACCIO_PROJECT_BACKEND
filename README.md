# Tomato Live — Order Dispatch & Live Tracking Backend

Production-minded backend for **Tomato Live**, designed to handle **~50,000 food orders per day** in a single city with strict concurrency guarantees, asynchronous dispatch, real-time SSE tracking, signed payment webhooks, and grounded AI support.

> **Project Status:** **Phase 0 Complete** (Repository inspection, architecture decisions, modular Spring Boot 3.3.4 / Java 21 scaffold, Docker Compose, GitHub Actions CI, and baseline docs). Business modules, migrations, APIs, and tests are implemented incrementally phase by phase.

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

    API -->|ACID Tx + Outbox| PG[(PostgreSQL)]
    LOC -->|GEOADD + Heartbeat| RD[(Redis)]
    PG -->|Outbox Relay| MQ[(RabbitMQ)]
    MQ -->|Async Jobs + DLQ| WRK[Dispatch Worker]
    WRK -->|GEOSEARCH| RD
    WRK -->|FOR UPDATE / Offers / Reservations| PG
    WRK -->|Publish Tracking Events| RD
    RD -->|Pub/Sub Fan-out| SSE
    SSE -->|Last-Event-ID Replay| PG
```

### Core Architectural Principles

1. **PostgreSQL is the single source of truth** for orders, payments, riders, capacity, offers, assignments, outbox events, and audit history.
2. **No in-memory truth** — order assignments, capacity limits, and SSE distribution never rely on process-local state.
3. **Redis GEO + Heartbeats** serve high-frequency rider pings (~5s) and fast radius discovery without flooding PostgreSQL writes.
4. **Transactional Outbox + RabbitMQ** guarantee dispatch jobs are never lost between database commits and broker publishing; dispatch never executes synchronously inside HTTP requests.
5. **Atomic capacity reservations** with `SELECT ... FOR UPDATE`, unique constraints, and DB/server-time expiry prevent double assignment, capacity overflow, and expired-offer acceptance races.
6. **Fail-closed security** — stateless JWT RBAC, raw-body HMAC-SHA256 webhook verification with constant-time comparison, and feature-flagged evaluation endpoints disabled by default.

---

## Technology Stack

| Component | Technology |
| --- | --- |
| Language | Java 21 (LTS) |
| Framework | Spring Boot 3.3.4 |
| Build Tool | Maven |
| Database | PostgreSQL 16 + Flyway |
| Geospatial & Pub/Sub | Redis 7 (`GEO`, heartbeats, Pub/Sub) |
| Message Broker | RabbitMQ 3.13 (publisher confirms + DLQ) |
| Security | Spring Security + JWT (`jjwt 0.12.6`) |
| Real-Time Tracking | Server-Sent Events (SSE) |
| API Docs | OpenAPI 3 / Swagger UI at `/docs` |
| Formatting & Quality | Spotless (Google Java Format), Maven Enforcer, `-Xlint` |
| Testing | JUnit 5, Mockito, Testcontainers |
| Local Orchestration | Docker & Docker Compose |
| CI/CD | GitHub Actions |

---

## Modular Monolith Layout

All modules live under `com.tomatolive`:

| Module | Responsibility |
| --- | --- |
| `auth` | JWT issuance/validation, security filter chain, RBAC |
| `users` | User accounts and role management |
| `actors` | Actor profiles and gated `POST /api/eval/actors` hook |
| `restaurants` | Restaurants and menu items catalog |
| `orders` | Order lifecycle, state machine, event history, idempotency |
| `payments` | Payments and HMAC-SHA256 webhook verification |
| `dispatch` | Outbox relay, RabbitMQ worker, offers, capacity reservations, retries/DLQ |
| `riders` | Rider profiles, carrying capacity, availability state |
| `locations` | 5-second rider GPS ingestion, Redis GEO, heartbeat/offline detection |
| `tracking` | Authenticated SSE gateway, Redis Pub/Sub fan-out, Haversine ETA |
| `support` | Grounded AI support adapter, allowlisted tools, delay classification |
| `notifications` | Outbound notification hooks |
| `common` | Shared error envelopes, exceptions, utilities |
| `infrastructure` | Spring config, OpenAPI, Security baseline, time/clock, DB/Redis/MQ setup |

---

## API Contract (Target Endpoints)

- **Orders:** `POST /api/orders`, `POST /api/orders/:id/status`, `GET /api/orders/:id`, `GET /api/orders/:id/track`
- **Riders:** `POST /api/riders/:id/location`, `POST /api/riders/:id/offers/:offerId/accept`, `GET /api/riders/:id/offers`
- **Payments:** `POST /api/payments/webhook`
- **AI Support:** `POST /api/support/ask`
- **Evaluation (feature-flagged):** `POST /api/eval/actors`
- **Swagger UI:** `/docs` (OpenAPI JSON at `/v3/api-docs`)

---

## Local Setup

### Prerequisites
- Java 21 (if multiple JDKs are installed, set `JAVA_HOME` to JDK 21)
- Maven 3.9+
- Docker & Docker Compose (for PostgreSQL, Redis, RabbitMQ, and Testcontainers)

### 1. Configure Environment
```bash
cp .env.example .env
# Populate JWT_SECRET and PAYMENT_WEBHOOK_SECRET before running outside tests.
```

### 2. Start Infrastructure (or Full Stack)
```bash
docker compose up -d postgres redis rabbitmq
# Or build and start everything including the app:
docker compose up --build
```

### 3. Build & Test
```bash
mvn spotless:check
mvn test
mvn verify   # Runs *IT.java Testcontainers integration tests (requires Docker)
```

> On macOS with multiple Homebrew JDKs:
> ```bash
> JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home mvn test
> ```

---

## Documentation Index

- [Architecture Decision Records (ADRs)](docs/architecture/decisions.md)
- [Data Model Overview](docs/architecture/data-model.md)
- [Dispatch & Concurrency Design](docs/architecture/dispatch.md)

---

## Implementation Roadmap

- [x] **Phase 0:** Repository inspection, architecture decisions, Spring Boot scaffold, Docker Compose, CI
- [ ] **Phase 1:** Database design, Flyway migrations, domain models
- [ ] **Phase 2:** JWT authentication, roles, eval actors hook, order APIs
- [ ] **Phase 3:** Order state machine and idempotency
- [ ] **Phase 4:** Payment webhook verification
- [ ] **Phase 5:** Rider location ingestion and Redis GEO
- [ ] **Phase 6:** RabbitMQ and async dispatch + outbox relay
- [ ] **Phase 7:** Atomic offers, capacity reservations, concurrency handling
- [ ] **Phase 8:** Timeout handling, expiry race safety, rider acceptance
- [ ] **Phase 9:** SSE tracking and Haversine ETA
- [ ] **Phase 10:** Grounded AI support and delay classification
- [ ] **Phase 11:** Integration, concurrency, and security tests
- [ ] **Phase 12:** Load simulation (100 riders, 300 orders / 2 min) and optimization
- [ ] **Phase 13:** Docker hardening, CI/CD, deployment docs
- [ ] **Phase 14:** Security review, interview prep guide, final evaluation
