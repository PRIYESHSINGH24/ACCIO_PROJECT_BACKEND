package com.tomatolive.tracking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tomatolive.common.util.HaversineCalculator;
import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EtaServiceTest {

  private final RiderLocationService locationService = mock(RiderLocationService.class);
  private final RestaurantRepository restaurantRepository = mock(RestaurantRepository.class);
  private final Instant now = Instant.parse("2026-12-23T02:00:00Z");

  private EtaService etaService() {
    TomatoProperties props =
        new TomatoProperties(
            new TomatoProperties.JwtProperties(
                "jwt-secret-key-at-least-32-bytes-long-abc",
                "tomato-live",
                "tomato-live-api",
                3600),
            new TomatoProperties.PaymentProperties("whsec_test", 300),
            new TomatoProperties.EvalProperties(false),
            new TomatoProperties.DispatchProperties(5.0, 30, 60, 5, 1000, true),
            new TomatoProperties.TrackingProperties(new BigDecimal("24.0"), 60, 15000),
            new TomatoProperties.AiProperties("deterministic", ""));
    return new EtaService(locationService, restaurantRepository, props);
  }

  @Test
  void returnsUnavailableWhenRiderLocationIsStale() {
    UUID riderId = UUID.randomUUID();
    Order order =
        new Order(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            new BigDecimal("199.00"),
            "INR",
            12.9716,
            77.5946,
            "Addr",
            now);
    order.transitionTo(OrderStatus.PICKED_UP, now);
    order.assignRider(riderId, now);

    when(locationService.getLatestLocation(riderId))
        .thenReturn(
            Optional.of(
                new RiderLocationSnapshot(
                    riderId, 12.95, 77.58, 20.0, now.minusSeconds(90), true)));

    EtaResult eta = etaService().calculateEta(order);

    assertThat(eta.available()).isFalse();
    assertThat(eta.etaMinutes()).isNull();
    assertThat(eta.reason()).isEqualTo("LOCATION_STALE");
  }

  @Test
  void calculatesEtaFromHaversineAndRecentSpeedWhenPickedUp() {
    UUID riderId = UUID.randomUUID();
    Order order =
        new Order(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            new BigDecimal("199.00"),
            "INR",
            12.9716,
            77.5946,
            "Addr",
            now);
    order.transitionTo(OrderStatus.PICKED_UP, now);
    order.assignRider(riderId, now);

    when(locationService.getLatestLocation(riderId))
        .thenReturn(
            Optional.of(new RiderLocationSnapshot(riderId, 12.9352, 77.6245, 25.0, now, false)));

    EtaResult eta = etaService().calculateEta(order);

    assertThat(eta.available()).isTrue();
    assertThat(eta.etaMinutes()).isPositive();
    assertThat(eta.speedKmhUsed()).isEqualTo(25.0);
    assertThat(eta.distanceKm())
        .isCloseTo(
            HaversineCalculator.distanceKm(12.9352, 77.6245, 12.9716, 77.5946),
            org.assertj.core.data.Offset.offset(0.05));
  }

  @Test
  void returnsUnavailableWhenUnassigned() {
    Order order =
        new Order(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            new BigDecimal("199.00"),
            "INR",
            12.9716,
            77.5946,
            "Addr",
            now);
    order.transitionTo(OrderStatus.READY, now);

    EtaResult eta = etaService().calculateEta(order);

    assertThat(eta.available()).isFalse();
    assertThat(eta.reason()).isEqualTo("RIDER_UNASSIGNED");
  }
}
