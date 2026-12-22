# Tomato Live — Technical Interview Preparation Guide

This document maps common backend & distributed-systems interview questions directly to our implementation.

---

### 1. How does the system prevent two riders from accepting the same order?
1. **Partial unique index** `uq_rider_offers_one_pending_per_order` guarantees at most one `PENDING` offer per order.
2. **Partial unique index** `uq_order_assignments_one_active_per_order` guarantees at most one `ACTIVE` rider assignment per order even if application logic ever regresses.
3. `DispatchEngineService.acceptOffer` locks `orders` and `rider_offers` with `SELECT ... FOR UPDATE`, verifies `offer.riderId == riderId`, `offer.status == PENDING`, and `order.assignedRiderId == null` inside one PostgreSQL transaction.
4. Covered by `DispatchConcurrencyIT.duplicateDispatchMessagesCreateAtMostOnePendingOffer` and `concurrentAcceptOnSameOfferAllowsExactlyOneWinner`.

### 2. How do you enforce rider capacity under concurrent requests?
- Capacity is **reserved when issuing an offer** (not just on acceptance) in `rider_capacity_reservations`.
- During dispatch, `DispatchEngineService` locks the `riders` row (`findByIdForUpdate`), then counts `ACTIVE` assignments + `RESERVED` holds. If `active + reserved >= max_capacity`, the rider is skipped.
- Covered by `DispatchConcurrencyIT.concurrentOffersNeverExceedRiderCapacity`.

### 3. What happens when a rider accepts at the exact moment the 30-second offer expires?
- Both `acceptOffer` and `expireOverdueOffers` lock the same `rider_offers` row with `SELECT ... FOR UPDATE`, so strictly one transaction proceeds first.
- Even if the expiry sweep has **not** run yet, `acceptOffer` checks `offer.expiresAt > SELECT NOW()` using **PostgreSQL server time** (never JVM/client clock). If expired, it commits lazy expiry + releases the reservation + enqueues re-dispatch via `TransactionTemplate` and returns HTTP `409 OFFER_EXPIRED`.

### 4. How does RabbitMQ ensure dispatch jobs are not lost?
- We use the **Transactional Outbox pattern**: `OrderService.updateStatus(..., READY)` inserts an `outbox_events` row inside the exact same DB transaction as the order update.
- `OutboxRelayService` polls pending rows with `FOR UPDATE SKIP LOCKED`, publishes persistent messages with `CorrelationData`, and marks them `PUBLISHED`.
- Exhausted/poison jobs land in `tomato.dispatch.dlq` with structured error logs.

### 5. Why PostgreSQL for authoritative assignment state instead of Redis or Java locks?
- JVM `synchronized` locks only protect a single instance.
- Redis GEO is eventually consistent/ephemeral (failover/restart risk) and lacks multi-table ACID transactions + relational foreign keys.
- PostgreSQL gives durable row-level locks, `UNIQUE` partial indexes, `CHECK` constraints, and authoritative `NOW()`.

### 6. Why Redis GEO for rider discovery?
- Finding nearby riders across a city requires sub-millisecond geospatial indexing (`GEOSEARCH` ascending by distance). Scanning all riders in Java memory or running unindexed bounding-box SQL scans degrades badly at scale.

### 7. How do we handle 5-second rider location updates without crushing PostgreSQL?
- Pings hit `RiderLocationService` and write only to Redis (`GEOADD riders:geo`, `ZADD riders:heartbeat`, and a TTL-bounded hash `riders:loc:<id>` for latest metadata/speed). Zero per-ping PostgreSQL row writes.
- Out-of-order pings (older timestamp or non-increasing sequence) are rejected with `409 OUT_OF_ORDER_LOCATION`.

### 8. How does the system detect offline riders?
- Heartbeat timestamps live in the Redis sorted set `riders:heartbeat` separately from the GEO set.
- `findNearbyOnlineRiders` filters out any rider whose heartbeat is older than `RIDER_OFFLINE_SECONDS` (default 60s), so offline riders never receive new offers.

### 9. How does SSE work across multiple application instances?
- Each instance holds only its own open HTTP `SseEmitter` objects in `SseEmitterRegistry`.
- Events publish to **Redis Pub/Sub** (`tracking:orders`), so every instance fans out updates to its local subscribers regardless of which instance processed the status change or location ping.
- Reconnecting clients send `Last-Event-ID`, and `OrderTrackingController` replays missed durable events from PostgreSQL `order_events` (`BIGSERIAL id`).

### 10. How is ETA calculated (and how do we avoid fake ETAs)?
- `EtaService` uses `HaversineCalculator` distance (rider → restaurant → customer before pickup; rider → customer after pickup) divided by recent valid movement speed (clamped 5–80 km/h) or configurable `avgCitySpeedKmh` (default 24 km/h).
- If rider is unassigned, location is missing, or location is stale (>60s), ETA returns `{available: false, eta_minutes: null, reason: ...}` explicitly.

### 11. How does webhook signature verification prevent forged or replayed payments?
- `PaymentWebhookController` reads raw `byte[]` body directly (no JSON re-serialization before HMAC).
- `PaymentWebhookSignatureVerifier` computes `HMAC-SHA256(secret, "<t>.<rawBody>")`, enforces a timestamp drift window (`webhookToleranceSeconds = 300s`), and compares bytes with constant-time `MessageDigest.isEqual`.

### 12. How do we handle duplicate webhook events?
- `payment_webhook_events.event_id` has a `UNIQUE` constraint.
- Same `event_id` + same SHA-256 `payload_hash` → idempotent `200 OK` (`duplicate`).
- Same `event_id` + different `payload_hash` → `409 WEBHOOK_EVENT_CONFLICT`.
- Concurrent duplicate deliveries racing on insert catch `DataIntegrityViolationException` and re-read the committed record.

### 13. How does AI support avoid hallucinating order information?
- `AiSupportService` verifies customer ownership from JWT + DB **before** running any tool and ignores order IDs embedded in prompt text.
- Only 6 explicit read-only tools in `SupportToolRegistry.ALLOWLIST` are permitted (no arbitrary SQL).
- `DelayClassifierService` derives reasons strictly from recorded evidence and persists them in `delay_classifications`.
- `DeterministicGroundedAiAdapter` builds transparent answers solely from structured tool results and gracefully falls back if an external adapter fails.

### 14. How would you scale from 50,000 to 500,000 daily orders?
- Split API and Dispatch Worker deployments using `DISPATCH_WORKER_ENABLED=false/true`.
- Batch Redis heartbeat lookups with `ZMSCORE` (pipelined single round-trip instead of per-member `ZSCORE`).
- Partition `order_events`, `outbox_events`, and `rider_offers` by time (monthly/weekly) and add retention archiving.
- Use PgBouncer in transaction pooling mode, read replicas for `GET /api/orders/{id}` and support queries, and city-sharded Redis GEO keys (`riders:geo:<city_id>`) + sharded RabbitMQ queues per zone.
- Replace Haversine ETA with cached road-network routing / traffic matrix (e.g., OSRM/Valhalla).
