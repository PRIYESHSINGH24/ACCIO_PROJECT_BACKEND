-- Tomato Live: Initial Authoritative Schema (Phase 1)
-- Enforces invariants with PKs, FKs, CHECK constraints, and partial unique indexes.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------------------
-- 1. Identity & Actors
-- ---------------------------------------------------------------------------
CREATE TABLE roles (
    id          SMALLINT PRIMARY KEY,
    name        VARCHAR(32) NOT NULL UNIQUE
);

INSERT INTO roles (id, name) VALUES
    (1, 'CUSTOMER'),
    (2, 'RESTAURANT'),
    (3, 'RIDER'),
    (4, 'ADMIN');

CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255),
    role_id         SMALLINT NOT NULL REFERENCES roles(id),
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE customers (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    display_name    VARCHAR(160) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE restaurants (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    name            VARCHAR(200) NOT NULL,
    lat             DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng             DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180),
    is_open         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE riders (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    display_name    VARCHAR(160) NOT NULL,
    max_capacity    INTEGER NOT NULL CHECK (max_capacity > 0 AND max_capacity <= 20),
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ---------------------------------------------------------------------------
-- 2. Catalog & Orders
-- ---------------------------------------------------------------------------
CREATE TABLE menu_items (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    restaurant_id   UUID NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    name            VARCHAR(200) NOT NULL,
    price           NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    available       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_menu_items_restaurant ON menu_items(restaurant_id);

CREATE TABLE orders (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id         UUID NOT NULL REFERENCES customers(id),
    restaurant_id       UUID NOT NULL REFERENCES restaurants(id),
    assigned_rider_id   UUID REFERENCES riders(id),
    status              VARCHAR(32) NOT NULL CHECK (status IN (
                            'PAYMENT_PENDING', 'PLACED', 'ACCEPTED', 'READY',
                            'PICKED_UP', 'DELIVERED', 'CANCELLED'
                        )),
    total               NUMERIC(12, 2) NOT NULL CHECK (total >= 0),
    currency            VARCHAR(3) NOT NULL DEFAULT 'INR',
    delivery_lat        DOUBLE PRECISION NOT NULL CHECK (delivery_lat BETWEEN -90 AND 90),
    delivery_lng        DOUBLE PRECISION NOT NULL CHECK (delivery_lng BETWEEN -180 AND 180),
    delivery_address    VARCHAR(500),
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    placed_at           TIMESTAMPTZ,
    accepted_at         TIMESTAMPTZ,
    ready_at            TIMESTAMPTZ,
    picked_up_at        TIMESTAMPTZ,
    delivered_at        TIMESTAMPTZ,
    cancelled_at        TIMESTAMPTZ
);

CREATE INDEX idx_orders_customer_created ON orders(customer_id, created_at DESC);
CREATE INDEX idx_orders_restaurant_status ON orders(restaurant_id, status);
CREATE INDEX idx_orders_rider_status ON orders(assigned_rider_id, status) WHERE assigned_rider_id IS NOT NULL;
CREATE INDEX idx_orders_status ON orders(status);

CREATE TABLE order_items (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id        UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    menu_item_id    UUID REFERENCES menu_items(id),
    item_name       VARCHAR(200) NOT NULL,
    unit_price      NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    quantity        INTEGER NOT NULL CHECK (quantity > 0),
    line_total      NUMERIC(12, 2) NOT NULL CHECK (line_total >= 0)
);

CREATE INDEX idx_order_items_order ON order_items(order_id);

CREATE TABLE order_events (
    id              BIGSERIAL PRIMARY KEY,
    order_id        UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    previous_status VARCHAR(32),
    new_status      VARCHAR(32) NOT NULL,
    actor_id        UUID,
    actor_role      VARCHAR(32),
    reason          VARCHAR(255),
    metadata        JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_order_events_order_id ON order_events(order_id, id);

-- ---------------------------------------------------------------------------
-- 3. Payments & Webhook Deduplication
-- ---------------------------------------------------------------------------
CREATE TABLE payments (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id                UUID NOT NULL UNIQUE REFERENCES orders(id),
    amount                  NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    currency                VARCHAR(3) NOT NULL DEFAULT 'INR',
    status                  VARCHAR(32) NOT NULL CHECK (status IN (
                                'PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED'
                            )),
    provider_payment_id     VARCHAR(255),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE payment_webhook_events (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id                VARCHAR(255) NOT NULL UNIQUE,
    event_type              VARCHAR(100) NOT NULL,
    order_id                UUID REFERENCES orders(id),
    payload_hash            VARCHAR(64) NOT NULL,
    raw_payload             TEXT NOT NULL,
    signature_header        VARCHAR(512) NOT NULL,
    signature_timestamp     BIGINT NOT NULL,
    processing_status       VARCHAR(32) NOT NULL CHECK (processing_status IN (
                                'PROCESSED', 'REJECTED', 'DUPLICATE'
                            )),
    received_at             TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_webhook_events_order ON payment_webhook_events(order_id) WHERE order_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- 4. API Idempotency
-- ---------------------------------------------------------------------------
CREATE TABLE idempotency_records (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id            UUID NOT NULL,
    endpoint            VARCHAR(160) NOT NULL,
    idempotency_key     VARCHAR(255) NOT NULL,
    request_hash        VARCHAR(64) NOT NULL,
    response_status     INTEGER NOT NULL,
    response_body       JSONB NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (actor_id, endpoint, idempotency_key)
);

-- ---------------------------------------------------------------------------
-- 5. Dispatch, Atomic Capacity Reservations & Assignments
-- ---------------------------------------------------------------------------
CREATE TABLE rider_offers (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            UUID NOT NULL REFERENCES orders(id),
    rider_id            UUID NOT NULL REFERENCES riders(id),
    status              VARCHAR(32) NOT NULL CHECK (status IN (
                            'PENDING', 'ACCEPTED', 'EXPIRED', 'DECLINED', 'CANCELLED'
                        )),
    distance_km         NUMERIC(10, 3) CHECK (distance_km IS NULL OR distance_km >= 0),
    attempt_number      INTEGER NOT NULL CHECK (attempt_number > 0),
    expires_at          TIMESTAMPTZ NOT NULL,
    responded_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Guarantee: at most one simultaneous PENDING offer per order.
CREATE UNIQUE INDEX uq_rider_offers_one_pending_per_order
    ON rider_offers(order_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_rider_offers_pending_expiry
    ON rider_offers(expires_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_rider_offers_rider_status
    ON rider_offers(rider_id, status, expires_at);

CREATE INDEX idx_rider_offers_order_history
    ON rider_offers(order_id, created_at);

CREATE TABLE rider_capacity_reservations (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    offer_id            UUID NOT NULL UNIQUE REFERENCES rider_offers(id) ON DELETE CASCADE,
    rider_id            UUID NOT NULL REFERENCES riders(id),
    order_id            UUID NOT NULL REFERENCES orders(id),
    status              VARCHAR(32) NOT NULL CHECK (status IN (
                            'RESERVED', 'CONVERTED', 'RELEASED'
                        )),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_capacity_res_rider_active
    ON rider_capacity_reservations(rider_id)
    WHERE status = 'RESERVED';

CREATE TABLE order_assignments (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            UUID NOT NULL REFERENCES orders(id),
    rider_id            UUID NOT NULL REFERENCES riders(id),
    offer_id            UUID NOT NULL UNIQUE REFERENCES rider_offers(id),
    status              VARCHAR(32) NOT NULL CHECK (status IN (
                            'ACTIVE', 'COMPLETED', 'CANCELLED'
                        )),
    assigned_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at        TIMESTAMPTZ
);

-- Guarantee: an order can NEVER have two active riders.
CREATE UNIQUE INDEX uq_order_assignments_one_active_per_order
    ON order_assignments(order_id)
    WHERE status = 'ACTIVE';

CREATE INDEX idx_order_assignments_rider_active
    ON order_assignments(rider_id)
    WHERE status = 'ACTIVE';

-- ---------------------------------------------------------------------------
-- 6. Transactional Outbox
-- ---------------------------------------------------------------------------
CREATE TABLE outbox_events (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_type          VARCHAR(100) NOT NULL,
    aggregate_type      VARCHAR(64) NOT NULL,
    aggregate_id        UUID NOT NULL,
    payload             JSONB NOT NULL,
    status              VARCHAR(32) NOT NULL CHECK (status IN (
                            'PENDING', 'PUBLISHED', 'FAILED', 'DEAD_LETTER'
                        )),
    retry_count         INTEGER NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    next_attempt_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error          TEXT,
    published_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_outbox_pending
    ON outbox_events(next_attempt_at, created_at)
    WHERE status = 'PENDING';

-- ---------------------------------------------------------------------------
-- 7. Grounded AI Delay Classifications
-- ---------------------------------------------------------------------------
CREATE TABLE delay_classifications (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    reason              VARCHAR(64) NOT NULL CHECK (reason IN (
                            'RESTAURANT_PREPARATION',
                            'RIDER_UNAVAILABLE',
                            'HIGH_DEMAND',
                            'TRAFFIC_ESTIMATE',
                            'PAYMENT_DELAY',
                            'LOCATION_STALE',
                            'UNKNOWN'
                        )),
    evidence            JSONB NOT NULL,
    confidence          NUMERIC(4, 3) CHECK (confidence IS NULL OR (confidence >= 0 AND confidence <= 1)),
    classified_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_delay_classifications_order
    ON delay_classifications(order_id, classified_at DESC);
