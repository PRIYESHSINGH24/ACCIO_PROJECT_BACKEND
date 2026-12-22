# Dispatch & Concurrency Design (Implemented)

Key classes:
- `OutboxRelayService` (`src/main/java/com/tomatolive/infrastructure/outbox/OutboxRelayService.java`)
- `RabbitMqConfig` (`src/main/java/com/tomatolive/infrastructure/messaging/RabbitMqConfig.java`)
- `DispatchWorkerListener` (`src/main/java/com/tomatolive/dispatch/service/DispatchWorkerListener.java`)
- `DispatchEngineService` (`src/main/java/com/tomatolive/dispatch/service/DispatchEngineService.java`)
- `OfferExpiryScheduler` (`src/main/java/com/tomatolive/dispatch/service/OfferExpiryScheduler.java`)

## Deterministic Lock Ordering
To avoid deadlocks across dispatch workers, accept requests, cancellation, and expiry sweeps, locks are always acquired in strict order:
1. `orders` (`SELECT ... FOR UPDATE`)
2. `rider_offers` (`SELECT ... FOR UPDATE`)
3. `rider_capacity_reservations` (`SELECT ... FOR UPDATE`)
4. `riders` (`SELECT ... FOR UPDATE`) — when checking/reserving capacity during dispatch

## Why `TransactionTemplate` in `acceptOffer`?
When a rider attempts to accept an offer whose `expires_at <= NOW()` (PostgreSQL server time), the backend **must commit** the lazy `EXPIRED` status transition, reservation release, and re-dispatch outbox event *before* returning HTTP `409 Conflict` (`OFFER_EXPIRED`). Using Spring's `TransactionTemplate` guarantees a real transaction boundary without falling into the `@Transactional` self-invocation proxy-bypass trap.

## Retries & Dead-Letter Handling
- Outbox rows use `FOR UPDATE SKIP LOCKED` with exponential backoff up to `MAX_RETRIES = 10`, moving exhausted rows to `DEAD_LETTER`.
- When no eligible online riders are available, `DispatchEngineService` persists a delayed `outbox_events` retry with bounded exponential backoff. When `attempt >= maxRetryAttempts`, it logs an `ERROR` and publishes to `tomato.dispatch.dlq`.
- Poison/malformed RabbitMQ messages are rejected with `requeue=false` and routed automatically to `tomato.dispatch.dlq`.
