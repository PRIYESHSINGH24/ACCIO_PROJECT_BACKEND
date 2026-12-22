package com.tomatolive.orders.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "order_events")
public class OrderEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Column(name = "previous_status", length = 32)
  private String previousStatus;

  @Column(name = "new_status", nullable = false, length = 32)
  private String newStatus;

  @Column(name = "actor_id")
  private UUID actorId;

  @Column(name = "actor_role", length = 32)
  private String actorRole;

  @Column(length = 255)
  private String reason;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "jsonb")
  private String metadata;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected OrderEvent() {}

  public OrderEvent(
      UUID orderId,
      String previousStatus,
      String newStatus,
      UUID actorId,
      String actorRole,
      String reason,
      String metadata,
      Instant createdAt) {
    this.orderId = orderId;
    this.previousStatus = previousStatus;
    this.newStatus = newStatus;
    this.actorId = actorId;
    this.actorRole = actorRole;
    this.reason = reason;
    this.metadata = metadata != null ? metadata : "{}";
    this.createdAt = createdAt;
  }

  public Long getId() {
    return id;
  }

  public UUID getOrderId() {
    return orderId;
  }

  public String getPreviousStatus() {
    return previousStatus;
  }

  public String getNewStatus() {
    return newStatus;
  }

  public UUID getActorId() {
    return actorId;
  }

  public String getActorRole() {
    return actorRole;
  }

  public String getReason() {
    return reason;
  }

  public String getMetadata() {
    return metadata;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
