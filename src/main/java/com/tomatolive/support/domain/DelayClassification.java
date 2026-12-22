package com.tomatolive.support.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "delay_classifications")
public class DelayClassification {

  @Id private UUID id;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 64)
  private DelayReason reason;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "jsonb")
  private String evidence;

  @Column(precision = 4, scale = 3)
  private BigDecimal confidence;

  @Column(name = "classified_at", nullable = false)
  private Instant classifiedAt;

  protected DelayClassification() {}

  public DelayClassification(
      UUID id,
      UUID orderId,
      DelayReason reason,
      String evidence,
      BigDecimal confidence,
      Instant classifiedAt) {
    this.id = id;
    this.orderId = orderId;
    this.reason = reason;
    this.evidence = evidence;
    this.confidence = confidence;
    this.classifiedAt = classifiedAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrderId() {
    return orderId;
  }

  public DelayReason getReason() {
    return reason;
  }

  public String getEvidence() {
    return evidence;
  }

  public BigDecimal getConfidence() {
    return confidence;
  }

  public Instant getClassifiedAt() {
    return classifiedAt;
  }
}
