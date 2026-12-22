# Architecture Decision Records (ADRs)

## ADR-001: Modular Monolith with Deployable Worker Toggle
- **Status:** Accepted
- **Context:** Tomato Live must support ~50,000 orders/day (~0.6 avg orders/s, burstier during meal peaks) with strong transactional consistency between orders, payments, dispatch offers, and assignments.
- **Decision:** Build a single Spring Boot modular monolith with strict package boundaries (`auth`, `users`, `actors`, `restaurants`, `orders`, `payments`, `dispatch`, `riders`, `locations`, `tracking`, `support`, `notifications`, `common`, `infrastructure`). Control dispatch worker execution via `DISPATCH_WORKER_ENABLED` so API and worker processes can be scaled independently without microservices overhead.
- **Trade-offs:** Keeps local development, transactions, and testing simple while preserving clear extraction boundaries if scale reaches 500k+ orders/day.

## ADR-002: Java 21 LTS and Spring Boot 3.3.4
- **Status:** Accepted
- **Context:** The host environment has both JDK 21 and JDK 27 installed. Production tooling (Spotless, Testcontainers, Spring Boot, ByteBuddy) has mature, verified support for Java 21 LTS.
- **Decision:** Target Java 21 (`<release>21</release>`) with `maven-enforcer-plugin` enforcing `[21,)`. Pin CI and Docker images to Temurin 21.

## ADR-003: PostgreSQL as Authoritative Source of Truth
- **Status:** Accepted
- **Context:** Correctness guarantees (no double assignment, no rider capacity overflow, no expired-offer acceptance, idempotent webhooks) cannot depend on Redis or in-memory state.
- **Decision:** Use PostgreSQL 16 with Flyway migrations (`hibernate.ddl-auto=validate`) for all business state. Enforce invariants with transactions, `SELECT ... FOR UPDATE`, unique constraints, check constraints, and `NUMERIC(12,2)` for currency.

## ADR-004: Redis GEO + Heartbeat Separation for Rider Locations
- **Status:** Accepted
- **Context:** Riders ping every ~5 seconds. Writing every ping to PostgreSQL creates unnecessary write amplification and lock contention.
- **Decision:** Store latest rider coordinates in Redis GEO and per-rider heartbeat metadata (epoch/sequence + timestamp) separately. Riders without a valid ping for `RIDER_OFFLINE_SECONDS` (default 60s) are excluded from dispatch. Out-of-order pings are rejected. Redis restarts are tolerated safely because PostgreSQL remains authoritative for rider identity and capacity.

## ADR-005: Transactional Outbox + RabbitMQ for Async Dispatch
- **Status:** Accepted
- **Context:** Publishing directly to RabbitMQ inside an HTTP request risks dual-write loss (DB commit succeeds, broker publish fails) or phantom messages (broker publish succeeds, DB rolls back).
- **Decision:** Persist an `outbox_events` row inside the same PostgreSQL transaction as the `READY` order transition. A relay worker polls pending rows with `FOR UPDATE SKIP LOCKED`, publishes with RabbitMQ publisher confirms, and marks rows published. Consumers are idempotent and backed by bounded exponential backoff plus a dead-letter queue (DLQ).

## ADR-006: Stateless Multi-Instance SSE via Redis Pub/Sub + DB Replay
- **Status:** Accepted
- **Context:** Local `SseEmitter` registries lose updates across horizontally scaled instances.
- **Decision:** Publish tracking events (location, status, ETA) to Redis Pub/Sub so every instance delivers updates to its connected emitters. Persist durable order/status events in PostgreSQL so reconnecting clients can replay missed updates via `Last-Event-ID`.

## ADR-007: Fail-Closed Security & Environment-Injected Secrets
- **Status:** Accepted
- **Context:** Payment webhooks require strict HMAC-SHA256 raw-body verification, and evaluation actor creation (`POST /api/eval/actors`) must never be accidentally exposed.
- **Decision:** Deny all endpoints by default except OpenAPI (`/docs`, `/v3/api-docs`), Swagger assets, and Actuator health/info. Gate `POST /api/eval/actors` behind `ENABLE_EVAL_ACTORS=false` by default. Inject `PAYMENT_WEBHOOK_SECRET` and `JWT_SECRET` strictly via environment variables.
