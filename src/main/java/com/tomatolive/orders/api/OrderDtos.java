package com.tomatolive.orders.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {

  private OrderDtos() {}

  public record CreateOrderRequest(
      @JsonProperty("restaurant_id") @NotNull UUID restaurantId,
      @NotEmpty @Valid List<CreateOrderItemRequest> items,
      @JsonProperty("delivery_lat") @NotNull @DecimalMin("-90.0") @DecimalMax("90.0")
          Double deliveryLat,
      @JsonProperty("delivery_lng") @NotNull @DecimalMin("-180.0") @DecimalMax("180.0")
          Double deliveryLng,
      @JsonProperty("delivery_address") @Size(max = 500) String deliveryAddress) {}

  public record CreateOrderItemRequest(
      @JsonProperty("menu_item_id") @NotNull UUID menuItemId, @Min(1) @Max(100) int quantity) {}

  public record UpdateOrderStatusRequest(@NotNull String status, @Size(max = 255) String reason) {}

  public record OrderItemResponse(
      @JsonProperty("menu_item_id") UUID menuItemId,
      String name,
      @JsonProperty("unit_price") BigDecimal unitPrice,
      int quantity,
      @JsonProperty("line_total") BigDecimal lineTotal) {}

  /** Every order response MUST include id, status, and total. */
  public record OrderResponse(
      UUID id,
      String status,
      BigDecimal total,
      String currency,
      @JsonProperty("customer_id") UUID customerId,
      @JsonProperty("restaurant_id") UUID restaurantId,
      @JsonProperty("assigned_rider_id") UUID assignedRiderId,
      @JsonProperty("delivery_lat") double deliveryLat,
      @JsonProperty("delivery_lng") double deliveryLng,
      @JsonProperty("delivery_address") String deliveryAddress,
      List<OrderItemResponse> items,
      @JsonProperty("created_at") Instant createdAt,
      @JsonProperty("updated_at") Instant updatedAt) {}
}
