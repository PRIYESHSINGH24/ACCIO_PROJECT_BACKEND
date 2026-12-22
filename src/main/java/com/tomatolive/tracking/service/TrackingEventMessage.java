package com.tomatolive.tracking.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record TrackingEventMessage(
    @JsonProperty("event_id") Long eventId,
    @JsonProperty("order_id") UUID orderId,
    @JsonProperty("event_type") String eventType,
    @JsonProperty("occurred_at") Instant occurredAt,
    Map<String, Object> data) {}
