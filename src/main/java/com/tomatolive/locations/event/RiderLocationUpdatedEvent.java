package com.tomatolive.locations.event;

import java.time.Instant;
import java.util.UUID;

public record RiderLocationUpdatedEvent(
    UUID riderId, double lat, double lng, Double speedKmh, Instant updatedAt) {}
