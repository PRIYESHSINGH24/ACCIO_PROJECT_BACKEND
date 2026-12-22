package com.tomatolive.locations.service;

import java.time.Instant;
import java.util.UUID;

public record RiderLocationSnapshot(
    UUID riderId, double lat, double lng, Double speedKmh, Instant updatedAt, boolean stale) {}
