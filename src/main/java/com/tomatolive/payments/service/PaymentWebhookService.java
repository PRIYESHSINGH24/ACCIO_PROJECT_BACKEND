package com.tomatolive.payments.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.common.util.MoneyUtils;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.event.OrderStatusChangedEvent;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.orders.service.OrderStateMachine;
import com.tomatolive.payments.api.PaymentWebhookDtos.PaymentWebhookPayload;
import com.tomatolive.payments.api.PaymentWebhookDtos.PaymentWebhookResponse;
import com.tomatolive.payments.domain.Payment;
import com.tomatolive.payments.domain.PaymentStatus;
import com.tomatolive.payments.domain.PaymentWebhookEvent;
import com.tomatolive.payments.domain.WebhookProcessingStatus;
import com.tomatolive.payments.repository.PaymentRepository;
import com.tomatolive.payments.repository.PaymentWebhookEventRepository;
import com.tomatolive.payments.service.PaymentWebhookSignatureVerifier.ParsedSignature;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentWebhookService {

  public static final String PAYMENT_SUCCEEDED = "payment.succeeded";

  private final PaymentWebhookSignatureVerifier signatureVerifier;
  private final PaymentWebhookEventRepository webhookEventRepository;
  private final PaymentRepository paymentRepository;
  private final OrderRepository orderRepository;
  private final OrderEventRepository orderEventRepository;
  private final OrderStateMachine orderStateMachine;
  private final ApplicationEventPublisher eventPublisher;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public PaymentWebhookService(
      PaymentWebhookSignatureVerifier signatureVerifier,
      PaymentWebhookEventRepository webhookEventRepository,
      PaymentRepository paymentRepository,
      OrderRepository orderRepository,
      OrderEventRepository orderEventRepository,
      OrderStateMachine orderStateMachine,
      ApplicationEventPublisher eventPublisher,
      ObjectMapper objectMapper,
      Clock clock) {
    this.signatureVerifier = signatureVerifier;
    this.webhookEventRepository = webhookEventRepository;
    this.paymentRepository = paymentRepository;
    this.orderRepository = orderRepository;
    this.orderEventRepository = orderEventRepository;
    this.orderStateMachine = orderStateMachine;
    this.eventPublisher = eventPublisher;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Transactional
  public PaymentWebhookResponse processWebhook(String signatureHeader, byte[] rawBody) {
    // 1. Verify HMAC-SHA256 signature against exact raw body bytes and check timestamp drift.
    ParsedSignature parsedSignature = signatureVerifier.verify(signatureHeader, rawBody);

    String rawPayload = new String(rawBody, StandardCharsets.UTF_8);
    String payloadHash = MoneyUtils.sha256Hex(rawBody);

    PaymentWebhookPayload payload;
    try {
      payload = objectMapper.readValue(rawBody, PaymentWebhookPayload.class);
    } catch (IOException ex) {
      throw new DomainException(
          HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "Malformed webhook JSON payload");
    }

    if (payload.id() == null
        || payload.id().isBlank()
        || payload.type() == null
        || payload.type().isBlank()
        || payload.data() == null
        || payload.data().orderId() == null
        || payload.data().amount() == null) {
      throw new DomainException(
          HttpStatus.BAD_REQUEST,
          "INVALID_PAYLOAD",
          "Webhook payload must include id, type, data.order_id, and data.amount");
    }

    // 2. Check for duplicate or conflicting event ID.
    Optional<PaymentWebhookEvent> existingOpt = webhookEventRepository.findByEventId(payload.id());
    if (existingOpt.isPresent()) {
      return handleDuplicateOrConflict(existingOpt.get(), payloadHash, payload.data().orderId());
    }

    Instant now = Instant.now(clock);
    UUID orderId = payload.data().orderId();

    // 3. Persist event ID first (UNIQUE constraint serializes concurrent duplicate deliveries).
    PaymentWebhookEvent webhookEvent =
        new PaymentWebhookEvent(
            UUID.randomUUID(),
            payload.id(),
            payload.type(),
            orderId,
            payloadHash,
            rawPayload,
            signatureHeader,
            parsedSignature.timestampSeconds(),
            WebhookProcessingStatus.PROCESSED,
            now);
    try {
      webhookEventRepository.saveAndFlush(webhookEvent);
    } catch (DataIntegrityViolationException ex) {
      PaymentWebhookEvent concurrent =
          webhookEventRepository.findByEventId(payload.id()).orElseThrow(() -> ex);
      return handleDuplicateOrConflict(concurrent, payloadHash, orderId);
    }

    if (!PAYMENT_SUCCEEDED.equals(payload.type())) {
      return new PaymentWebhookResponse("ignored", payload.id(), orderId, null);
    }

    // 4. Lock order and verify state + exact monetary amount using BigDecimal.
    Order order =
        orderRepository
            .findByIdForUpdate(orderId)
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

    BigDecimal webhookAmount = payload.data().amount();
    if (!MoneyUtils.equalsAmount(webhookAmount, order.getTotal())) {
      throw new DomainException(
          HttpStatus.BAD_REQUEST,
          "AMOUNT_MISMATCH",
          "Webhook payment amount does not match authoritative order total");
    }

    orderStateMachine.validatePaymentPlacement(order);

    OrderStatus previousStatus = order.getStatus();
    order.transitionTo(OrderStatus.PLACED, now);
    orderRepository.save(order);

    Payment payment =
        paymentRepository
            .findByOrderId(orderId)
            .orElseGet(
                () ->
                    new Payment(
                        UUID.randomUUID(),
                        orderId,
                        order.getTotal(),
                        order.getCurrency(),
                        PaymentStatus.PENDING,
                        now));
    payment.markSucceeded(payload.id(), now);
    paymentRepository.save(payment);

    OrderEvent event =
        orderEventRepository.save(
            new OrderEvent(
                order.getId(),
                previousStatus.name(),
                OrderStatus.PLACED.name(),
                null,
                "SYSTEM_PAYMENT",
                "Verified payment webhook " + payload.id(),
                "{}",
                now));

    eventPublisher.publishEvent(
        new OrderStatusChangedEvent(
            event.getId(),
            order.getId(),
            order.getCustomerId(),
            previousStatus,
            OrderStatus.PLACED,
            now));

    return new PaymentWebhookResponse(
        "processed", payload.id(), order.getId(), order.getStatus().name());
  }

  private PaymentWebhookResponse handleDuplicateOrConflict(
      PaymentWebhookEvent existing, String payloadHash, UUID orderId) {
    if (!existing.getPayloadHash().equals(payloadHash)) {
      throw new DomainException(
          HttpStatus.CONFLICT,
          "WEBHOOK_EVENT_CONFLICT",
          "Event ID was already received with a different payload");
    }
    String currentOrderStatus =
        orderRepository.findById(orderId).map(o -> o.getStatus().name()).orElse(null);
    return new PaymentWebhookResponse(
        "duplicate", existing.getEventId(), orderId, currentOrderStatus);
  }
}
