package com.tomatolive.orders.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order {

  @Id private UUID id;

  @Column(name = "customer_id", nullable = false)
  private UUID customerId;

  @Column(name = "restaurant_id", nullable = false)
  private UUID restaurantId;

  @Column(name = "assigned_rider_id")
  private UUID assignedRiderId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private OrderStatus status;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal total;

  @Column(nullable = false, length = 3)
  private String currency;

  @Column(name = "delivery_lat", nullable = false)
  private double deliveryLat;

  @Column(name = "delivery_lng", nullable = false)
  private double deliveryLng;

  @Column(name = "delivery_address", length = 500)
  private String deliveryAddress;

  @Version
  @Column(nullable = false)
  private long version;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "placed_at")
  private Instant placedAt;

  @Column(name = "accepted_at")
  private Instant acceptedAt;

  @Column(name = "ready_at")
  private Instant readyAt;

  @Column(name = "picked_up_at")
  private Instant pickedUpAt;

  @Column(name = "delivered_at")
  private Instant deliveredAt;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  protected Order() {}

  public Order(
      UUID id,
      UUID customerId,
      UUID restaurantId,
      BigDecimal total,
      String currency,
      double deliveryLat,
      double deliveryLng,
      String deliveryAddress,
      Instant now) {
    this.id = id;
    this.customerId = customerId;
    this.restaurantId = restaurantId;
    this.status = OrderStatus.PAYMENT_PENDING;
    this.total = total;
    this.currency = currency;
    this.deliveryLat = deliveryLat;
    this.deliveryLng = deliveryLng;
    this.deliveryAddress = deliveryAddress;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public void transitionTo(OrderStatus next, Instant now) {
    this.status = next;
    this.updatedAt = now;
    switch (next) {
      case PLACED -> this.placedAt = now;
      case ACCEPTED -> this.acceptedAt = now;
      case READY -> this.readyAt = now;
      case PICKED_UP -> this.pickedUpAt = now;
      case DELIVERED -> this.deliveredAt = now;
      case CANCELLED -> this.cancelledAt = now;
      case PAYMENT_PENDING -> {}
    }
  }

  public void assignRider(UUID riderId, Instant now) {
    this.assignedRiderId = riderId;
    this.updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getCustomerId() {
    return customerId;
  }

  public UUID getRestaurantId() {
    return restaurantId;
  }

  public UUID getAssignedRiderId() {
    return assignedRiderId;
  }

  public OrderStatus getStatus() {
    return status;
  }

  public BigDecimal getTotal() {
    return total;
  }

  public String getCurrency() {
    return currency;
  }

  public double getDeliveryLat() {
    return deliveryLat;
  }

  public double getDeliveryLng() {
    return deliveryLng;
  }

  public String getDeliveryAddress() {
    return deliveryAddress;
  }

  public long getVersion() {
    return version;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public Instant getPlacedAt() {
    return placedAt;
  }

  public Instant getAcceptedAt() {
    return acceptedAt;
  }

  public Instant getReadyAt() {
    return readyAt;
  }

  public Instant getPickedUpAt() {
    return pickedUpAt;
  }

  public Instant getDeliveredAt() {
    return deliveredAt;
  }

  public Instant getCancelledAt() {
    return cancelledAt;
  }
}
