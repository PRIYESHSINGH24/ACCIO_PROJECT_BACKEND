package com.tomatolive.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rider_capacity_reservations")
public class RiderCapacityReservation {

  @Id private UUID id;

  @Column(name = "offer_id", nullable = false, unique = true)
  private UUID offerId;

  @Column(name = "rider_id", nullable = false)
  private UUID riderId;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private ReservationStatus status;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected RiderCapacityReservation() {}

  public RiderCapacityReservation(UUID id, UUID offerId, UUID riderId, UUID orderId, Instant now) {
    this.id = id;
    this.offerId = offerId;
    this.riderId = riderId;
    this.orderId = orderId;
    this.status = ReservationStatus.RESERVED;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public void convert(Instant now) {
    this.status = ReservationStatus.CONVERTED;
    this.updatedAt = now;
  }

  public void release(Instant now) {
    this.status = ReservationStatus.RELEASED;
    this.updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOfferId() {
    return offerId;
  }

  public UUID getRiderId() {
    return riderId;
  }

  public UUID getOrderId() {
    return orderId;
  }

  public ReservationStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
