package com.tomatolive.payments.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_webhook_events")
public class PaymentWebhookEvent {

  @Id private UUID id;

  @Column(name = "event_id", nullable = false, unique = true, length = 255)
  private String eventId;

  @Column(name = "event_type", nullable = false, length = 100)
  private String eventType;

  @Column(name = "order_id")
  private UUID orderId;

  @Column(name = "payload_hash", nullable = false, length = 64)
  private String payloadHash;

  @Column(name = "raw_payload", nullable = false, columnDefinition = "TEXT")
  private String rawPayload;

  @Column(name = "signature_header", nullable = false, length = 512)
  private String signatureHeader;

  @Column(name = "signature_timestamp", nullable = false)
  private long signatureTimestamp;

  @Enumerated(EnumType.STRING)
  @Column(name = "processing_status", nullable = false, length = 32)
  private WebhookProcessingStatus processingStatus;

  @Column(name = "received_at", nullable = false)
  private Instant receivedAt;

  protected PaymentWebhookEvent() {}

  public PaymentWebhookEvent(
      UUID id,
      String eventId,
      String eventType,
      UUID orderId,
      String payloadHash,
      String rawPayload,
      String signatureHeader,
      long signatureTimestamp,
      WebhookProcessingStatus processingStatus,
      Instant receivedAt) {
    this.id = id;
    this.eventId = eventId;
    this.eventType = eventType;
    this.orderId = orderId;
    this.payloadHash = payloadHash;
    this.rawPayload = rawPayload;
    this.signatureHeader = signatureHeader;
    this.signatureTimestamp = signatureTimestamp;
    this.processingStatus = processingStatus;
    this.receivedAt = receivedAt;
  }

  public UUID getId() {
    return id;
  }

  public String getEventId() {
    return eventId;
  }

  public String getEventType() {
    return eventType;
  }

  public UUID getOrderId() {
    return orderId;
  }

  public String getPayloadHash() {
    return payloadHash;
  }

  public String getRawPayload() {
    return rawPayload;
  }

  public String getSignatureHeader() {
    return signatureHeader;
  }

  public long getSignatureTimestamp() {
    return signatureTimestamp;
  }

  public WebhookProcessingStatus getProcessingStatus() {
    return processingStatus;
  }

  public Instant getReceivedAt() {
    return receivedAt;
  }
}
