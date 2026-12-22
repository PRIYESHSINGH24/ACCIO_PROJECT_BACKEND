# Data Model Overview (Phase 1 Target)

PostgreSQL 16 is managed exclusively through versioned Flyway migrations under `src/main/resources/db/migration/`. Hibernate runs with `ddl-auto: validate`.

## Planned Core Tables

| Group | Tables | Key Invariants |
| --- | --- | --- |
| Identity & Actors | `users`, `roles`, `customers`, `restaurants`, `riders` | Unique emails/usernames, role integrity, rider `max_capacity > 0` check constraint |
| Catalog & Orders | `menu_items`, `orders`, `order_items`, `order_events` | `NUMERIC(12,2)` money, server-calculated totals, append-only status audit trail |
| Payments | `payments`, `payment_webhook_events` | Unique webhook `event_id` for replay/idempotency protection, raw payload hash |
| Idempotency | `idempotency_records` | Unique `(actor_id, idempotency_key)` scope to safely deduplicate retries |
| Dispatch | `rider_offers`, `rider_capacity_reservations`, `order_assignments` | Partial unique indexes: at most one `PENDING` offer per order, at most one active assignment per order, atomic reservation lifecycle |
| Messaging & AI | `outbox_events`, `delay_classifications` | Transactional outbox polling index, evidence-backed delay classification records |

Detailed ERD, column types, indexes, and constraints will be committed alongside `V1__initial_schema.sql` in Phase 1.
