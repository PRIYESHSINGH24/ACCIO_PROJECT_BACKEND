package com.tomatolive.tracking.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

public record EtaResult(
    boolean available,
    @JsonProperty("eta_minutes") Integer etaMinutes,
    @JsonProperty("distance_km") Double distanceKm,
    @JsonProperty("speed_kmh_used") Double speedKmhUsed,
    @JsonProperty("location_updated_at") Instant locationUpdatedAt,
    String reason) {

  public static EtaResult unavailable(String reason, Instant locationUpdatedAt) {
    return new EtaResult(false, null, null, null, locationUpdatedAt, reason);
  }
}
