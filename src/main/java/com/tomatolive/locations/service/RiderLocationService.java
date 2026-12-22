package com.tomatolive.locations.service;

import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.common.util.HaversineCalculator;
import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.locations.api.LocationDtos.UpdateLocationRequest;
import com.tomatolive.locations.api.LocationDtos.UpdateLocationResponse;
import com.tomatolive.locations.event.RiderLocationUpdatedEvent;
import com.tomatolive.riders.repository.RiderRepository;
import com.tomatolive.users.domain.RoleName;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class RiderLocationService {

  private static final Logger log = LoggerFactory.getLogger(RiderLocationService.class);

  public static final String GEO_KEY = "riders:geo";
  public static final String HEARTBEAT_KEY = "riders:heartbeat";
  private static final String META_KEY_PREFIX = "riders:loc:";

  private static final double MIN_REASONABLE_SPEED_KMH = 5.0;
  private static final double MAX_REASONABLE_SPEED_KMH = 80.0;

  private final StringRedisTemplate redisTemplate;
  private final RiderRepository riderRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final int offlineSeconds;
  private final Clock clock;

  public RiderLocationService(
      StringRedisTemplate redisTemplate,
      RiderRepository riderRepository,
      ApplicationEventPublisher eventPublisher,
      TomatoProperties properties,
      Clock clock) {
    this.redisTemplate = redisTemplate;
    this.riderRepository = riderRepository;
    this.eventPublisher = eventPublisher;
    this.offlineSeconds = properties.dispatch().riderOfflineSeconds();
    this.clock = clock;
  }

  public UpdateLocationResponse updateLocation(
      UUID riderId, UpdateLocationRequest request, AuthenticatedActor actor) {
    if (actor.role() != RoleName.ADMIN
        && !(actor.role() == RoleName.RIDER && actor.actorId().equals(riderId))) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Riders may only update their own location");
    }

    HaversineCalculator.validateCoordinates(request.lat(), request.lng());

    if (!riderRepository.existsById(riderId)) {
      throw new DomainException(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "Rider not found");
    }

    Instant now = Instant.now(clock);
    long nowMs = now.toEpochMilli();
    long pingTsMs = request.timestampMs() != null ? request.timestampMs() : nowMs;

    // Reject pings claiming to be far in the future (>30s clock skew).
    if (pingTsMs > nowMs + 30_000L) {
      throw new DomainException(
          HttpStatus.BAD_REQUEST,
          "INVALID_TIMESTAMP",
          "Location timestamp cannot be far in the future");
    }

    String metaKey = META_KEY_PREFIX + riderId;
    Map<Object, Object> previous = redisTemplate.opsForHash().entries(metaKey);
    Double estimatedSpeedKmh = null;

    if (!previous.isEmpty()) {
      Long prevTsMs = parseLong(previous.get("updated_at_ms"));
      Long prevSeq = parseLong(previous.get("seq"));

      if (prevTsMs != null && pingTsMs < prevTsMs) {
        throw new DomainException(
            HttpStatus.CONFLICT,
            "OUT_OF_ORDER_LOCATION",
            "Rejected out-of-order location update (older timestamp)");
      }
      if (request.seq() != null && prevSeq != null && request.seq() <= prevSeq) {
        throw new DomainException(
            HttpStatus.CONFLICT,
            "OUT_OF_ORDER_LOCATION",
            "Rejected out-of-order location update (non-increasing sequence)");
      }

      Double prevLat = parseDouble(previous.get("lat"));
      Double prevLng = parseDouble(previous.get("lng"));
      if (prevLat != null && prevLng != null && prevTsMs != null && pingTsMs > prevTsMs) {
        double distKm =
            HaversineCalculator.distanceKm(prevLat, prevLng, request.lat(), request.lng());
        double hours = (pingTsMs - prevTsMs) / 3_600_000.0;
        if (hours > 0.0005 && distKm >= 0.005) {
          double rawSpeed = distKm / hours;
          if (rawSpeed >= MIN_REASONABLE_SPEED_KMH && rawSpeed <= MAX_REASONABLE_SPEED_KMH) {
            estimatedSpeedKmh = Math.round(rawSpeed * 10.0) / 10.0;
          }
        }
      }
    }

    // Store GEO position (longitude first per Redis/GeoJSON convention).
    redisTemplate
        .opsForGeo()
        .add(GEO_KEY, new Point(request.lng(), request.lat()), riderId.toString());

    // Maintain heartbeat separately from GEO index using server arrival timestamp.
    redisTemplate.opsForZSet().add(HEARTBEAT_KEY, riderId.toString(), pingTsMs);

    redisTemplate
        .opsForHash()
        .putAll(
            metaKey,
            Map.of(
                "lat", Double.toString(request.lat()),
                "lng", Double.toString(request.lng()),
                "updated_at_ms", Long.toString(pingTsMs),
                "seq", request.seq() != null ? Long.toString(request.seq()) : "",
                "speed_kmh", estimatedSpeedKmh != null ? Double.toString(estimatedSpeedKmh) : ""));
    redisTemplate.expire(metaKey, Duration.ofSeconds(Math.max(offlineSeconds * 2L, 120L)));

    Instant updatedAt = Instant.ofEpochMilli(pingTsMs);
    eventPublisher.publishEvent(
        new RiderLocationUpdatedEvent(
            riderId, request.lat(), request.lng(), estimatedSpeedKmh, updatedAt));

    return new UpdateLocationResponse(
        riderId, request.lat(), request.lng(), estimatedSpeedKmh, updatedAt, true);
  }

  public List<NearbyRider> findNearbyOnlineRiders(
      double lat, double lng, double radiusKm, int maxResults) {
    HaversineCalculator.validateCoordinates(lat, lng);
    long cutoffMs = Instant.now(clock).toEpochMilli() - (offlineSeconds * 1000L);

    try {
      Circle area = new Circle(new Point(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS));
      RedisGeoCommands.GeoRadiusCommandArgs args =
          RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
              .includeDistance()
              .sortAscending()
              .limit(maxResults);

      GeoResults<RedisGeoCommands.GeoLocation<String>> results =
          redisTemplate.opsForGeo().radius(GEO_KEY, area, args);
      if (results == null || results.getContent().isEmpty()) {
        return List.of();
      }

      List<NearbyRider> onlineRiders = new ArrayList<>();
      for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : results.getContent()) {
        String member = result.getContent().getName();
        Double heartbeatMs = redisTemplate.opsForZSet().score(HEARTBEAT_KEY, member);
        if (heartbeatMs == null || heartbeatMs.longValue() < cutoffMs) {
          // Prune stale cache entries lazily; PostgreSQL remains authoritative for rider records.
          continue;
        }
        try {
          UUID riderId = UUID.fromString(member);
          double distKm =
              result.getDistance() != null ? result.getDistance().getValue() : Double.MAX_VALUE;
          onlineRiders.add(new NearbyRider(riderId, distKm));
        } catch (IllegalArgumentException ignored) {
          log.warn("Ignoring malformed riderId in Redis GEO set: {}", member);
        }
      }
      return onlineRiders;
    } catch (RuntimeException ex) {
      log.error("Redis GEO lookup failed; returning empty candidate list for retry", ex);
      return List.of();
    }
  }

  public Optional<RiderLocationSnapshot> getLatestLocation(UUID riderId) {
    try {
      Map<Object, Object> entries = redisTemplate.opsForHash().entries(META_KEY_PREFIX + riderId);
      if (entries.isEmpty()) {
        return Optional.empty();
      }
      Double lat = parseDouble(entries.get("lat"));
      Double lng = parseDouble(entries.get("lng"));
      Long updatedMs = parseLong(entries.get("updated_at_ms"));
      Double speed = parseDouble(entries.get("speed_kmh"));
      if (lat == null || lng == null || updatedMs == null) {
        return Optional.empty();
      }
      Instant updatedAt = Instant.ofEpochMilli(updatedMs);
      boolean stale = updatedAt.isBefore(Instant.now(clock).minusSeconds(offlineSeconds));
      return Optional.of(new RiderLocationSnapshot(riderId, lat, lng, speed, updatedAt, stale));
    } catch (RuntimeException ex) {
      log.warn("Failed to read rider location snapshot for {} from Redis", riderId, ex);
      return Optional.empty();
    }
  }

  private static Long parseLong(Object value) {
    if (value == null) {
      return null;
    }
    String s = value.toString();
    if (s.isBlank()) {
      return null;
    }
    try {
      return Long.parseLong(s);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static Double parseDouble(Object value) {
    if (value == null) {
      return null;
    }
    String s = value.toString();
    if (s.isBlank()) {
      return null;
    }
    try {
      return Double.parseDouble(s);
    } catch (NumberFormatException ex) {
      return null;
    }
  }
}
