package com.tomatolive.infrastructure.outbox;

import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.infrastructure.messaging.RabbitMqConfig;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
    name = "tomato.dispatch.worker-enabled",
    havingValue = "true",
    matchIfMissing = true)
public class OutboxRelayService {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);
  private static final int BATCH_SIZE = 50;
  private static final int MAX_RETRIES = 10;

  private final OutboxEventRepository outboxRepository;
  private final RabbitTemplate rabbitTemplate;
  private final TomatoProperties properties;
  private final Clock clock;

  public OutboxRelayService(
      OutboxEventRepository outboxRepository,
      RabbitTemplate rabbitTemplate,
      TomatoProperties properties,
      Clock clock) {
    this.outboxRepository = outboxRepository;
    this.rabbitTemplate = rabbitTemplate;
    this.properties = properties;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${tomato.outbox.poll-ms:250}")
  @Transactional
  public int relayPendingEvents() {
    List<OutboxEvent> events = outboxRepository.claimPendingEvents(BATCH_SIZE);
    if (events.isEmpty()) {
      return 0;
    }

    int published = 0;
    for (OutboxEvent event : events) {
      Instant now = Instant.now(clock);
      try {
        Message message =
            MessageBuilder.withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.getId().toString())
                .setHeader("event_type", event.getEventType())
                .build();

        rabbitTemplate.send(
            RabbitMqConfig.DISPATCH_EXCHANGE,
            RabbitMqConfig.DISPATCH_ROUTING_KEY,
            message,
            new CorrelationData(event.getId().toString()));

        event.markPublished(now);
        published++;
      } catch (RuntimeException ex) {
        long backoffMs =
            Math.min(
                60_000L,
                properties.dispatch().retryBaseDelayMs()
                    * (1L << Math.min(event.getRetryCount(), 6)));
        event.recordFailure(ex.getMessage(), MAX_RETRIES, now.plusMillis(backoffMs));
        log.warn(
            "Failed to publish outbox event {} (attempt {}): {}",
            event.getId(),
            event.getRetryCount(),
            ex.getMessage());
      }
    }
    outboxRepository.saveAll(events);
    return published;
  }
}
