package com.tomatolive.restaurants.repository;

import com.tomatolive.restaurants.domain.MenuItem;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {
  List<MenuItem> findByRestaurantIdAndAvailableTrue(UUID restaurantId);
}
