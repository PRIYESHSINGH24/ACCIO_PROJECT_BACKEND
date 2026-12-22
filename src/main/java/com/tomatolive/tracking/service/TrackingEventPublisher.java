package com.tomatolive.tracking.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.locations.event.RiderLocationUpdatedEvent;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.event.OrderStatusChangedEvent;
import com.tomatolive.orders.repository.OrderRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class TrackingEventPublisher {

  private static final Logger log = LoggerFactory.getLogger(TrackingEventPublisher.class);
  public static final String REDIS_CHANNEL = "tracking:orders";

  private static final List<OrderStatus> TRACKABLE_STATUSES =
      List.of(OrderStatus.READY, OrderStatus.PICKED_UP);

  private final StringRedisTemplate redisTemplate;
  private final OrderRepository orderRepository;
  private final EtaService etaService;
  private final ObjectMapper objectMapper;

  public TrackingEventPublisher(
      StringRedisTemplate redisTemplate,
      OrderRepository orderRepository,
      EtaService etaService,
      ObjectMapper objectMapper) {
    this.redisTemplate = redisTemplate;
    this.orderRepository = orderRepository;
    this.etaService = etaService;
    this.objectMapper = objectMapper;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onOrderStatusChanged(OrderStatusChangedEvent event) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put(
        "previous_status", event.previousStatus() != null ? event.previousStatus().name() : null);
    data.put("status", event.newStatus().name());

    TrackingEventMessage message =
        new TrackingEventMessage(
            event.eventId(), event.orderId(), "status_update", event.occurredAt(), data);
    publish(message);
  }

  @EventListener
  public void onRiderLocationUpdated(RiderLocationUpdatedEvent event) {
    List<Order> activeOrders =
        orderRepository.findByAssignedRiderIdAndStatusIn(event.riderId(), TRACKABLE_STATUSES);
    if (activeOrders.isEmpty()) {
      return;
    }
    RiderLocationSnapshot snapshot =
        new RiderLocationSnapshot(
            event.riderId(), event.lat(), event.lng(), event.speedKmh(), event.updatedAt(), false);

    for (Order order : activeOrders) {
      EtaResult eta = etaService.calculateFromLocation(order, snapshot);
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("rider_id", event.riderId().toString());
      data.put("lat", event.lat());
      data.put("lng", event.lng());
      data.put("speed_kmh", event.speedKmh());
      data.put("eta", eta);

      TrackingEventMessage message =
          new TrackingEventMessage(null, order.getId(), "location_update", event.updatedAt(), data);
      publish(message);
    }
  }

  private void publish(TrackingEventMessage message) {
    try {
      String json = objectMapper.writeValueAsString(message);
      redisTemplate.convertAndSend(REDIS_CHANNEL, json);
    } catch (JsonProcessingException | RuntimeException ex) {
      log.warn(
          "Failed to publish tracking event to Redis Pub/Sub for order {}", message.orderId(), ex);
    }
  }
}
