package com.tomatolive.payments.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;

public final class PaymentWebhookDtos {

  private PaymentWebhookDtos() {}

  public record PaymentWebhookPayload(String id, String type, PaymentWebhookData data) {}

  public record PaymentWebhookData(@JsonProperty("order_id") UUID orderId, BigDecimal amount) {}

  public record PaymentWebhookResponse(
      String status,
      @JsonProperty("event_id") String eventId,
      @JsonProperty("order_id") UUID orderId,
      @JsonProperty("order_status") String orderStatus) {}
}
