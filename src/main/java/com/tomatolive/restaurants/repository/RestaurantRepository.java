package com.tomatolive.restaurants.repository;

import com.tomatolive.restaurants.domain.Restaurant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {
  Optional<Restaurant> findByUserId(UUID userId);
}
