package com.tomatolive.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rider_offers")
public class RiderOffer {

  @Id private UUID id;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Column(name = "rider_id", nullable = false)
  private UUID riderId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private OfferStatus status;

  @Column(name = "distance_km", precision = 10, scale = 3)
  private BigDecimal distanceKm;

  @Column(name = "attempt_number", nullable = false)
  private int attemptNumber;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "responded_at")
  private Instant respondedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected RiderOffer() {}

  public RiderOffer(
      UUID id,
      UUID orderId,
      UUID riderId,
      BigDecimal distanceKm,
      int attemptNumber,
      Instant expiresAt,
      Instant createdAt) {
    this.id = id;
    this.orderId = orderId;
    this.riderId = riderId;
    this.status = OfferStatus.PENDING;
    this.distanceKm = distanceKm;
    this.attemptNumber = attemptNumber;
    this.expiresAt = expiresAt;
    this.createdAt = createdAt;
  }

  public void markAccepted(Instant now) {
    this.status = OfferStatus.ACCEPTED;
    this.respondedAt = now;
  }

  public void markExpired(Instant now) {
    this.status = OfferStatus.EXPIRED;
    this.respondedAt = now;
  }

  public void markDeclined(Instant now) {
    this.status = OfferStatus.DECLINED;
    this.respondedAt = now;
  }

  public void markCancelled(Instant now) {
    this.status = OfferStatus.CANCELLED;
    this.respondedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrderId() {
    return orderId;
  }

  public UUID getRiderId() {
    return riderId;
  }

  public OfferStatus getStatus() {
    return status;
  }

  public BigDecimal getDistanceKm() {
    return distanceKm;
  }

  public int getAttemptNumber() {
    return attemptNumber;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getRespondedAt() {
    return respondedAt;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
