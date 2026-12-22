package com.tomatolive.tracking.service;

import com.tomatolive.common.util.HaversineCalculator;
import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.restaurants.domain.Restaurant;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class EtaService {

  private final RiderLocationService locationService;
  private final RestaurantRepository restaurantRepository;
  private final double defaultSpeedKmh;

  public EtaService(
      RiderLocationService locationService,
      RestaurantRepository restaurantRepository,
      TomatoProperties properties) {
    this.locationService = locationService;
    this.restaurantRepository = restaurantRepository;
    this.defaultSpeedKmh = properties.tracking().avgCitySpeedKmh().doubleValue();
  }

  public EtaResult calculateEta(Order order) {
    if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
      return EtaResult.unavailable("ORDER_TERMINAL", null);
    }
    if (order.getAssignedRiderId() == null) {
      return EtaResult.unavailable("RIDER_UNASSIGNED", null);
    }

    Optional<RiderLocationSnapshot> locationOpt =
        locationService.getLatestLocation(order.getAssignedRiderId());
    if (locationOpt.isEmpty()) {
      return EtaResult.unavailable("LOCATION_MISSING", null);
    }

    RiderLocationSnapshot loc = locationOpt.get();
    if (loc.stale()) {
      return EtaResult.unavailable("LOCATION_STALE", loc.updatedAt());
    }

    return calculateFromLocation(order, loc);
  }

  public EtaResult calculateFromLocation(Order order, RiderLocationSnapshot loc) {
    if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
      return EtaResult.unavailable("ORDER_TERMINAL", loc.updatedAt());
    }
    if (loc.stale()) {
      return EtaResult.unavailable("LOCATION_STALE", loc.updatedAt());
    }

    double distanceKm;
    if (order.getStatus() == OrderStatus.PICKED_UP) {
      distanceKm =
          HaversineCalculator.distanceKm(
              loc.lat(), loc.lng(), order.getDeliveryLat(), order.getDeliveryLng());
    } else {
      Optional<Restaurant> restOpt = restaurantRepository.findById(order.getRestaurantId());
      if (restOpt.isEmpty()) {
        return EtaResult.unavailable("RESTAURANT_LOCATION_MISSING", loc.updatedAt());
      }
      Restaurant rest = restOpt.get();
      distanceKm =
          HaversineCalculator.distanceKm(loc.lat(), loc.lng(), rest.getLat(), rest.getLng())
              + HaversineCalculator.distanceKm(
                  rest.getLat(), rest.getLng(), order.getDeliveryLat(), order.getDeliveryLng());
    }

    double speedKmh =
        (loc.speedKmh() != null && loc.speedKmh() >= 5.0) ? loc.speedKmh() : defaultSpeedKmh;
    int etaMinutes = Math.max(1, (int) Math.ceil((distanceKm / speedKmh) * 60.0));
    double roundedDist = Math.round(distanceKm * 100.0) / 100.0;

    return new EtaResult(true, etaMinutes, roundedDist, speedKmh, loc.updatedAt(), null);
  }
}
