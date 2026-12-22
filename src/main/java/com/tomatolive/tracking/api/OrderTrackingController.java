package com.tomatolive.tracking.api;

import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.tracking.service.EtaResult;
import com.tomatolive.tracking.service.EtaService;
import com.tomatolive.tracking.service.SseEmitterRegistry;
import com.tomatolive.users.domain.RoleName;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Tracking")
public class OrderTrackingController {

  private final OrderRepository orderRepository;
  private final OrderEventRepository orderEventRepository;
  private final RiderLocationService locationService;
  private final EtaService etaService;
  private final SseEmitterRegistry emitterRegistry;

  public OrderTrackingController(
      OrderRepository orderRepository,
      OrderEventRepository orderEventRepository,
      RiderLocationService locationService,
      EtaService etaService,
      SseEmitterRegistry emitterRegistry) {
    this.orderRepository = orderRepository;
    this.orderEventRepository = orderEventRepository;
    this.locationService = locationService;
    this.etaService = etaService;
    this.emitterRegistry = emitterRegistry;
  }

  @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      summary = "Subscribe to real-time SSE tracking for an order",
      description =
          "Only the customer owning the order (or ADMIN) may subscribe. Supports Last-Event-ID replay.")
  public SseEmitter trackOrder(
      @PathVariable UUID id,
      @RequestHeader(value = "Last-Event-ID", required = false) String lastEventIdHeader) {
    AuthenticatedActor actor = SecurityUtils.requireActor();
    Order order =
        orderRepository
            .findById(id)
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

    if (actor.role() != RoleName.ADMIN
        && !(actor.role() == RoleName.CUSTOMER && order.getCustomerId().equals(actor.actorId()))) {
      throw new DomainException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only the customer owning this order can subscribe to live tracking");
    }

    SseEmitter emitter = emitterRegistry.register(id);

    // 1. Send initial tracking snapshot with authoritative state + honest ETA.
    Optional<RiderLocationSnapshot> locationOpt =
        order.getAssignedRiderId() != null
            ? locationService.getLatestLocation(order.getAssignedRiderId())
            : Optional.empty();
    EtaResult eta = etaService.calculateEta(order);

    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put("id", order.getId());
    snapshot.put("status", order.getStatus().name());
    snapshot.put("total", order.getTotal());
    snapshot.put("assigned_rider_id", order.getAssignedRiderId());
    snapshot.put("rider_location", locationOpt.orElse(null));
    snapshot.put("eta", eta);
    emitterRegistry.send(emitter, id, "snapshot", null, snapshot);

    // 2. Replay missed durable order events when Last-Event-ID is provided.
    if (lastEventIdHeader != null && !lastEventIdHeader.isBlank()) {
      try {
        long lastId = Long.parseLong(lastEventIdHeader.trim());
        List<OrderEvent> missed =
            orderEventRepository.findByOrderIdAndIdGreaterThanOrderByIdAsc(id, lastId);
        for (OrderEvent event : missed) {
          Map<String, Object> data = new LinkedHashMap<>();
          data.put("previous_status", event.getPreviousStatus());
          data.put("status", event.getNewStatus());
          data.put("reason", event.getReason());
          data.put("occurred_at", event.getCreatedAt());
          emitterRegistry.send(emitter, id, "status_update", Long.toString(event.getId()), data);
        }
      } catch (NumberFormatException ignored) {
        // Ignore malformed Last-Event-ID without breaking connection.
      }
    }

    return emitter;
  }
}
