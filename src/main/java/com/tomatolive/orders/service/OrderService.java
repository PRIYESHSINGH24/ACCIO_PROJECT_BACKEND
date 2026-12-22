package com.tomatolive.orders.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.common.util.MoneyUtils;
import com.tomatolive.dispatch.domain.AssignmentStatus;
import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.repository.OrderAssignmentRepository;
import com.tomatolive.dispatch.repository.RiderCapacityReservationRepository;
import com.tomatolive.dispatch.repository.RiderOfferRepository;
import com.tomatolive.infrastructure.outbox.OutboxEvent;
import com.tomatolive.infrastructure.outbox.OutboxEventRepository;
import com.tomatolive.orders.api.OrderDtos.CreateOrderItemRequest;
import com.tomatolive.orders.api.OrderDtos.CreateOrderRequest;
import com.tomatolive.orders.api.OrderDtos.OrderItemResponse;
import com.tomatolive.orders.api.OrderDtos.OrderResponse;
import com.tomatolive.orders.domain.IdempotencyRecord;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.domain.OrderItem;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.event.OrderStatusChangedEvent;
import com.tomatolive.orders.repository.IdempotencyRecordRepository;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.orders.repository.OrderItemRepository;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.payments.domain.Payment;
import com.tomatolive.payments.domain.PaymentStatus;
import com.tomatolive.payments.repository.PaymentRepository;
import com.tomatolive.restaurants.domain.MenuItem;
import com.tomatolive.restaurants.domain.Restaurant;
import com.tomatolive.restaurants.repository.MenuItemRepository;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import com.tomatolive.users.domain.RoleName;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

  public static final String CREATE_ORDER_ENDPOINT = "POST /api/orders";
  public static final String EVENT_ORDER_READY = "ORDER_READY";
  private static final String DEFAULT_CURRENCY = "INR";

  private final OrderRepository orderRepository;
  private final OrderItemRepository orderItemRepository;
  private final OrderEventRepository orderEventRepository;
  private final IdempotencyRecordRepository idempotencyRepository;
  private final RestaurantRepository restaurantRepository;
  private final MenuItemRepository menuItemRepository;
  private final PaymentRepository paymentRepository;
  private final OutboxEventRepository outboxEventRepository;
  private final RiderOfferRepository riderOfferRepository;
  private final RiderCapacityReservationRepository reservationRepository;
  private final OrderAssignmentRepository assignmentRepository;
  private final OrderStateMachine stateMachine;
  private final ApplicationEventPublisher eventPublisher;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public OrderService(
      OrderRepository orderRepository,
      OrderItemRepository orderItemRepository,
      OrderEventRepository orderEventRepository,
      IdempotencyRecordRepository idempotencyRepository,
      RestaurantRepository restaurantRepository,
      MenuItemRepository menuItemRepository,
      PaymentRepository paymentRepository,
      OutboxEventRepository outboxEventRepository,
      RiderOfferRepository riderOfferRepository,
      RiderCapacityReservationRepository reservationRepository,
      OrderAssignmentRepository assignmentRepository,
      OrderStateMachine stateMachine,
      ApplicationEventPublisher eventPublisher,
      ObjectMapper objectMapper,
      Clock clock) {
    this.orderRepository = orderRepository;
    this.orderItemRepository = orderItemRepository;
    this.orderEventRepository = orderEventRepository;
    this.idempotencyRepository = idempotencyRepository;
    this.restaurantRepository = restaurantRepository;
    this.menuItemRepository = menuItemRepository;
    this.paymentRepository = paymentRepository;
    this.outboxEventRepository = outboxEventRepository;
    this.riderOfferRepository = riderOfferRepository;
    this.reservationRepository = reservationRepository;
    this.assignmentRepository = assignmentRepository;
    this.stateMachine = stateMachine;
    this.eventPublisher = eventPublisher;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Transactional
  public OrderResponse createOrder(
      CreateOrderRequest request, String idempotencyKey, AuthenticatedActor actor) {
    if (actor.role() != RoleName.CUSTOMER) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only customers can create orders");
    }

    String requestHash = MoneyUtils.sha256Hex(toJson(request));
    if (idempotencyKey != null && !idempotencyKey.isBlank()) {
      Optional<IdempotencyRecord> existing =
          idempotencyRepository.findByActorIdAndEndpointAndIdempotencyKey(
              actor.actorId(), CREATE_ORDER_ENDPOINT, idempotencyKey.trim());
      if (existing.isPresent()) {
        IdempotencyRecord record = existing.get();
        if (!record.getRequestHash().equals(requestHash)) {
          throw new DomainException(
              HttpStatus.CONFLICT,
              "IDEMPOTENCY_CONFLICT",
              "Idempotency-Key was already used with a different request payload");
        }
        return fromJson(record.getResponseBody(), OrderResponse.class);
      }
    }

    Restaurant restaurant =
        restaurantRepository
            .findById(request.restaurantId())
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));
    if (!restaurant.isOpen()) {
      throw new DomainException(
          HttpStatus.CONFLICT, "RESTAURANT_CLOSED", "Restaurant is currently closed");
    }

    Instant now = Instant.now(clock);
    UUID orderId = UUID.randomUUID();
    BigDecimal total = BigDecimal.ZERO.setScale(MoneyUtils.SCALE, MoneyUtils.ROUNDING);
    List<OrderItem> itemsToSave = new ArrayList<>();

    for (CreateOrderItemRequest itemReq : request.items()) {
      MenuItem menuItem =
          menuItemRepository
              .findById(itemReq.menuItemId())
              .orElseThrow(
                  () ->
                      new DomainException(
                          HttpStatus.NOT_FOUND,
                          "MENU_ITEM_NOT_FOUND",
                          "Menu item not found: " + itemReq.menuItemId()));
      if (!menuItem.getRestaurant().getId().equals(restaurant.getId())) {
        throw new DomainException(
            HttpStatus.BAD_REQUEST,
            "INVALID_MENU_ITEM",
            "Menu item does not belong to the requested restaurant");
      }
      if (!menuItem.isAvailable()) {
        throw new DomainException(
            HttpStatus.CONFLICT,
            "MENU_ITEM_UNAVAILABLE",
            "Menu item is unavailable: " + menuItem.getName());
      }
      // Always compute prices server-side with BigDecimal.
      BigDecimal unitPrice = MoneyUtils.normalize(menuItem.getPrice());
      BigDecimal lineTotal = MoneyUtils.lineTotal(unitPrice, itemReq.quantity());
      total = total.add(lineTotal);
      itemsToSave.add(
          new OrderItem(
              UUID.randomUUID(),
              orderId,
              menuItem.getId(),
              menuItem.getName(),
              unitPrice,
              itemReq.quantity(),
              lineTotal));
    }

    Order order =
        new Order(
            orderId,
            actor.actorId(),
            restaurant.getId(),
            total,
            DEFAULT_CURRENCY,
            request.deliveryLat(),
            request.deliveryLng(),
            request.deliveryAddress(),
            now);
    orderRepository.save(order);
    orderItemRepository.saveAll(itemsToSave);

    paymentRepository.save(
        new Payment(
            UUID.randomUUID(), orderId, total, DEFAULT_CURRENCY, PaymentStatus.PENDING, now));

    OrderEvent createdEvent =
        orderEventRepository.save(
            new OrderEvent(
                orderId,
                null,
                OrderStatus.PAYMENT_PENDING.name(),
                actor.actorId(),
                actor.role().name(),
                "Order created",
                "{}",
                now));

    OrderResponse response = toResponse(order, itemsToSave);

    if (idempotencyKey != null && !idempotencyKey.isBlank()) {
      idempotencyRepository.save(
          new IdempotencyRecord(
              UUID.randomUUID(),
              actor.actorId(),
              CREATE_ORDER_ENDPOINT,
              idempotencyKey.trim(),
              requestHash,
              HttpStatus.CREATED.value(),
              toJson(response),
              now));
    }

    eventPublisher.publishEvent(
        new OrderStatusChangedEvent(
            createdEvent.getId(),
            order.getId(),
            order.getCustomerId(),
            null,
            OrderStatus.PAYMENT_PENDING,
            now));

    return response;
  }

  @Transactional(readOnly = true)
  public OrderResponse getOrder(UUID orderId, AuthenticatedActor actor) {
    Order order =
        orderRepository
            .findById(orderId)
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

    if (!stateMachine.canAccessOrder(order, actor)) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Not authorized to view this order");
    }

    List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
    return toResponse(order, items);
  }

  @Transactional
  public OrderResponse updateStatus(
      UUID orderId, String targetStatusRaw, String reason, AuthenticatedActor actor) {
    OrderStatus targetStatus;
    try {
      targetStatus = OrderStatus.valueOf(targetStatusRaw.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new DomainException(
          HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown order status: " + targetStatusRaw);
    }

    Order order =
        orderRepository
            .findByIdForUpdate(orderId)
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

    OrderStatus previousStatus = order.getStatus();
    stateMachine.validateHttpTransition(order, targetStatus, actor);

    Instant now = Instant.now(clock);
    order.transitionTo(targetStatus, now);
    orderRepository.save(order);

    OrderEvent event =
        orderEventRepository.save(
            new OrderEvent(
                order.getId(),
                previousStatus.name(),
                targetStatus.name(),
                actor.actorId(),
                actor.role().name(),
                reason,
                "{}",
                now));

    if (targetStatus == OrderStatus.READY) {
      // Transactional outbox guarantees dispatch message is persisted atomically with READY.
      String payload =
          toJson(
              Map.of(
                  "order_id", order.getId().toString(),
                  "restaurant_id", order.getRestaurantId().toString(),
                  "attempt", 1,
                  "excluded_rider_ids", List.of()));
      outboxEventRepository.save(
          new OutboxEvent(
              UUID.randomUUID(), EVENT_ORDER_READY, "ORDER", order.getId(), payload, now));
    } else if (targetStatus == OrderStatus.DELIVERED) {
      assignmentRepository
          .findByOrderIdAndStatus(order.getId(), AssignmentStatus.ACTIVE)
          .ifPresent(
              assignment -> {
                assignment.complete(now);
                assignmentRepository.save(assignment);
              });
    } else if (targetStatus == OrderStatus.CANCELLED) {
      cleanupDispatchOnCancellation(order.getId(), now);
    }

    eventPublisher.publishEvent(
        new OrderStatusChangedEvent(
            event.getId(),
            order.getId(),
            order.getCustomerId(),
            previousStatus,
            targetStatus,
            now));

    List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
    return toResponse(order, items);
  }

  private void cleanupDispatchOnCancellation(UUID orderId, Instant now) {
    riderOfferRepository
        .findByOrderIdAndStatus(orderId, OfferStatus.PENDING)
        .ifPresent(
            offer -> {
              offer.markCancelled(now);
              riderOfferRepository.save(offer);
              reservationRepository
                  .findByOfferIdForUpdate(offer.getId())
                  .ifPresent(
                      reservation -> {
                        reservation.release(now);
                        reservationRepository.save(reservation);
                      });
            });

    assignmentRepository
        .findByOrderIdAndStatus(orderId, AssignmentStatus.ACTIVE)
        .ifPresent(
            assignment -> {
              assignment.cancel(now);
              assignmentRepository.save(assignment);
            });
  }

  private OrderResponse toResponse(Order order, List<OrderItem> items) {
    List<OrderItemResponse> itemResponses =
        items.stream()
            .map(
                i ->
                    new OrderItemResponse(
                        i.getMenuItemId(),
                        i.getItemName(),
                        i.getUnitPrice(),
                        i.getQuantity(),
                        i.getLineTotal()))
            .toList();
    return new OrderResponse(
        order.getId(),
        order.getStatus().name(),
        order.getTotal(),
        order.getCurrency(),
        order.getCustomerId(),
        order.getRestaurantId(),
        order.getAssignedRiderId(),
        order.getDeliveryLat(),
        order.getDeliveryLng(),
        order.getDeliveryAddress(),
        itemResponses,
        order.getCreatedAt(),
        order.getUpdatedAt());
  }

  private String toJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize JSON payload", ex);
    }
  }

  private <T> T fromJson(String json, Class<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize cached idempotency response", ex);
    }
  }
}
