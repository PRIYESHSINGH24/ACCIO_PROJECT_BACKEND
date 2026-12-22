package com.tomatolive.orders.repository;

import com.tomatolive.orders.domain.OrderEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderEventRepository extends JpaRepository<OrderEvent, Long> {
  List<OrderEvent> findByOrderIdOrderByIdAsc(UUID orderId);

  List<OrderEvent> findByOrderIdAndIdGreaterThanOrderByIdAsc(UUID orderId, Long afterId);
}
