package com.tomatolive.locations.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public final class LocationDtos {

  private LocationDtos() {}

  public record UpdateLocationRequest(
      @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
      @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lng,
      @JsonProperty("timestamp_ms") Long timestampMs,
      Long seq) {}

  public record UpdateLocationResponse(
      @JsonProperty("rider_id") UUID riderId,
      double lat,
      double lng,
      @JsonProperty("speed_kmh") Double speedKmh,
      @JsonProperty("updated_at") Instant updatedAt,
      boolean online) {}
}
