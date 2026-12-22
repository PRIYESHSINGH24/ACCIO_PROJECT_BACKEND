# Data Model Reference (`V1__initial_schema.sql`)

PostgreSQL 16 schema managed exclusively via Flyway (`src/main/resources/db/migration/V1__initial_schema.sql`). Hibernate runs with `ddl-auto: validate`.

| Table | Purpose | Key Constraints & Indexes |
| --- | --- | --- |
| `roles` | Seeded roles (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`) | `PK(id)`, `UNIQUE(name)` |
| `users` | Auth identity records | `PK(id)`, `UNIQUE(email)`, `FK(role_id)` |
| `customers` | Customer profiles | `PK(id)`, `UNIQUE(user_id)` |
| `restaurants` | Restaurant metadata & coordinates | `lat BETWEEN -90 AND 90`, `lng BETWEEN -180 AND 180` |
| `riders` | Rider profiles & carrying capacity | `CHECK(max_capacity > 0 AND max_capacity <= 20)` |
| `menu_items` | Authoritative server-side pricing catalog | `price NUMERIC(12,2) CHECK(price >= 0)` |
| `orders` | Order lifecycle & optimistic `@Version` | `status CHECK(...)`, `total NUMERIC(12,2)`, customer/restaurant/rider indexes |
| `order_items` | Order line items (server-computed `line_total`) | `quantity > 0`, `unit_price >= 0`, `line_total >= 0` |
| `order_events` | Append-only audit trail & SSE replay cursor | `BIGSERIAL PK(id)`, `(order_id, id)` index |
| `payments` | Primary payment state per order | `UNIQUE(order_id)`, `status CHECK(...)` |
| `payment_webhook_events` | Replay/dedup ledger for signed webhooks | `UNIQUE(event_id)`, `payload_hash` (SHA-256) |
| `idempotency_records` | Scoped REST idempotency cache | `UNIQUE(actor_id, endpoint, idempotency_key)` |
| `rider_offers` | 30s time-bounded dispatch offers | **Partial unique index** `uq_rider_offers_one_pending_per_order WHERE status='PENDING'` |
| `rider_capacity_reservations` | Atomic capacity holds during `PENDING` offers | `UNIQUE(offer_id)`, partial index `WHERE status='RESERVED'` |
| `order_assignments` | Active/completed rider assignments | **Partial unique index** `uq_order_assignments_one_active_per_order WHERE status='ACTIVE'` |
| `outbox_events` | Transactional outbox for RabbitMQ relay | Partial index `idx_outbox_pending WHERE status='PENDING'` (`FOR UPDATE SKIP LOCKED`) |
| `delay_classifications` | Evidence-backed AI delay reasons | `reason CHECK(...)`, `confidence BETWEEN 0 AND 1`, `evidence JSONB` |
