package com.tomatolive.support.service;

import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.support.service.DelayClassifierService.DelayClassificationResult;
import com.tomatolive.tracking.service.EtaResult;
import com.tomatolive.tracking.service.EtaService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Explicit allowlist of read-only support tools bound to a pre-authorized Order. Arbitrary SQL,
 * cross-order lookups, and prompt-supplied order IDs are forbidden by design.
 */
@Component
public class SupportToolRegistry {

  public static final String TOOL_ORDER_SUMMARY = "get_order_summary";
  public static final String TOOL_LATEST_STATUS = "get_latest_order_status";
  public static final String TOOL_RIDER_LOCATION = "get_current_rider_location";
  public static final String TOOL_ORDER_ETA = "calculate_order_eta";
  public static final String TOOL_ORDER_TIMELINE = "get_order_timeline";
  public static final String TOOL_CLASSIFY_DELAY = "classify_delay_reason";

  public static final Set<String> ALLOWLIST =
      Set.of(
          TOOL_ORDER_SUMMARY,
          TOOL_LATEST_STATUS,
          TOOL_RIDER_LOCATION,
          TOOL_ORDER_ETA,
          TOOL_ORDER_TIMELINE,
          TOOL_CLASSIFY_DELAY);

  private final OrderEventRepository orderEventRepository;
  private final RiderLocationService locationService;
  private final EtaService etaService;
  private final DelayClassifierService delayClassifierService;

  public SupportToolRegistry(
      OrderEventRepository orderEventRepository,
      RiderLocationService locationService,
      EtaService etaService,
      DelayClassifierService delayClassifierService) {
    this.orderEventRepository = orderEventRepository;
    this.locationService = locationService;
    this.etaService = etaService;
    this.delayClassifierService = delayClassifierService;
  }

  public Map<String, Object> executeTool(String toolName, Order authorizedOrder) {
    if (!ALLOWLIST.contains(toolName)) {
      throw new SecurityException("Tool is not in the explicit support allowlist: " + toolName);
    }
    return switch (toolName) {
      case TOOL_ORDER_SUMMARY -> getOrderSummary(authorizedOrder);
      case TOOL_LATEST_STATUS -> getLatestOrderStatus(authorizedOrder);
      case TOOL_RIDER_LOCATION -> getCurrentRiderLocation(authorizedOrder);
      case TOOL_ORDER_ETA -> calculateOrderEta(authorizedOrder);
      case TOOL_ORDER_TIMELINE -> getOrderTimeline(authorizedOrder);
      case TOOL_CLASSIFY_DELAY -> classifyDelayReason(authorizedOrder);
      default -> throw new SecurityException("Unsupported tool: " + toolName);
    };
  }

  private Map<String, Object> getOrderSummary(Order order) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", order.getId().toString());
    out.put("status", order.getStatus().name());
    out.put("total", order.getTotal());
    out.put("currency", order.getCurrency());
    out.put("rider_assigned", order.getAssignedRiderId() != null);
    return out;
  }

  private Map<String, Object> getLatestOrderStatus(Order order) {
    return Map.of(
        "order_id", order.getId().toString(),
        "status", order.getStatus().name(),
        "updated_at", order.getUpdatedAt().toString());
  }

  private Map<String, Object> getCurrentRiderLocation(Order order) {
    if (order.getAssignedRiderId() == null) {
      return Map.of("available", false, "reason", "RIDER_UNASSIGNED");
    }
    Optional<RiderLocationSnapshot> locOpt =
        locationService.getLatestLocation(order.getAssignedRiderId());
    if (locOpt.isEmpty()) {
      return Map.of("available", false, "reason", "LOCATION_MISSING");
    }
    RiderLocationSnapshot loc = locOpt.get();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("available", !loc.stale());
    out.put("stale", loc.stale());
    out.put("lat", loc.lat());
    out.put("lng", loc.lng());
    out.put("updated_at", loc.updatedAt().toString());
    return out;
  }

  private Map<String, Object> calculateOrderEta(Order order) {
    EtaResult eta = etaService.calculateEta(order);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("available", eta.available());
    out.put("eta_minutes", eta.etaMinutes());
    out.put("distance_km", eta.distanceKm());
    out.put("reason", eta.reason());
    return out;
  }

  private Map<String, Object> getOrderTimeline(Order order) {
    List<OrderEvent> events = orderEventRepository.findByOrderIdOrderByIdAsc(order.getId());
    List<Map<String, Object>> timeline =
        events.stream()
            .map(
                e -> {
                  Map<String, Object> entry = new LinkedHashMap<>();
                  entry.put("status", e.getNewStatus());
                  entry.put("reason", e.getReason());
                  entry.put("at", e.getCreatedAt().toString());
                  return entry;
                })
            .toList();
    return Map.of("events", timeline);
  }

  private Map<String, Object> classifyDelayReason(Order order) {
    DelayClassificationResult res = delayClassifierService.classifyAndPersist(order);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("reason", res.reason().name());
    out.put("confidence", res.confidence());
    out.put("evidence", res.evidence());
    out.put("classified_at", res.classifiedAt().toString());
    return out;
  }
}
