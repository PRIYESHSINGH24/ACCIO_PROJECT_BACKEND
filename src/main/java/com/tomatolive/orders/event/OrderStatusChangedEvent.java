package com.tomatolive.orders.event;

import com.tomatolive.orders.domain.OrderStatus;
import java.time.Instant;
import java.util.UUID;

public record OrderStatusChangedEvent(
    Long eventId,
    UUID orderId,
    UUID customerId,
    OrderStatus previousStatus,
    OrderStatus newStatus,
    Instant occurredAt) {}
