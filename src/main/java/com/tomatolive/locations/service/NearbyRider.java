package com.tomatolive.locations.service;

import java.util.UUID;

public record NearbyRider(UUID riderId, double distanceKm) {}
