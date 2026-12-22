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
@Table(name = "order_assignments")
public class OrderAssignment {

  @Id private UUID id;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Column(name = "rider_id", nullable = false)
  private UUID riderId;

  @Column(name = "offer_id", nullable = false, unique = true)
  private UUID offerId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private AssignmentStatus status;

  @Column(name = "assigned_at", nullable = false)
  private Instant assignedAt;

  @Column(name = "completed_at")
  private Instant completedAt;

  protected OrderAssignment() {}

  public OrderAssignment(UUID id, UUID orderId, UUID riderId, UUID offerId, Instant assignedAt) {
    this.id = id;
    this.orderId = orderId;
    this.riderId = riderId;
    this.offerId = offerId;
    this.status = AssignmentStatus.ACTIVE;
    this.assignedAt = assignedAt;
  }

  public void complete(Instant now) {
    this.status = AssignmentStatus.COMPLETED;
    this.completedAt = now;
  }

  public void cancel(Instant now) {
    this.status = AssignmentStatus.CANCELLED;
    this.completedAt = now;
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

  public UUID getOfferId() {
    return offerId;
  }

  public AssignmentStatus getStatus() {
    return status;
  }

  public Instant getAssignedAt() {
    return assignedAt;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }
}
