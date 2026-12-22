# Dispatch & Concurrency Design (Phases 6–8 Target)

## End-to-End Flow

1. Restaurant transitions an order `ACCEPTED -> READY`.
2. In **one PostgreSQL transaction**, update `orders.status = 'READY'`, append an `order_events` row, and insert an `outbox_events` row (`ORDER_READY`).
3. Outbox relay claims unpublished rows using `FOR UPDATE SKIP LOCKED`, publishes to RabbitMQ with publisher confirms, and marks them published.
4. Dispatch worker consumes the message idempotently:
   - Loads and locks the order row (`SELECT ... FOR UPDATE`).
   - Skips if the order is no longer `READY`, already assigned, or already has a `PENDING` offer.
   - Queries Redis GEO for nearby riders within `DISPATCH_RADIUS_KM`, excluding offline riders (no heartbeat within `RIDER_OFFLINE_SECONDS`).
   - Evaluates eligible riders in ascending distance order inside PostgreSQL transactions, reserving capacity atomically and inserting a `PENDING` offer with `expires_at = NOW() + 30s`.
5. If a rider accepts (`POST /api/riders/:id/offers/:offerId/accept`):
   - Locks order, offer, and reservation rows in deterministic order to avoid deadlocks.
   - Checks `offer.status = 'PENDING'`, `offer.expires_at > NOW()` (database time!), `order.status = 'READY'`, and rider ownership.
   - Atomically transitions offer to `ACCEPTED`, converts reservation to an `order_assignments` row, and updates the order.
6. If the offer expires or is declined:
   - Marks offer `EXPIRED`/`DECLINED`, releases its capacity reservation **exactly once**, and enqueues the next dispatch attempt excluding previously offered riders.
7. If no riders are available:
   - Retries with bounded exponential backoff; exhausted messages route to the DLQ with structured logs for operator visibility.

## Concurrency Guarantees

- **Accept vs. Expiry Race:** Both lock the same `rider_offers` row with `FOR UPDATE`. Accept explicitly checks `expires_at > NOW()` against PostgreSQL server time, so even if the expiry worker has not run yet, an expired offer can never be accepted.
- **Double Assignment:** Enforced by unique active assignment constraint on `order_assignments`.
- **Capacity Overflow:** Capacity is reserved when creating the offer, not just on accept, and checked under the rider row lock (`SELECT ... FOR UPDATE`).
