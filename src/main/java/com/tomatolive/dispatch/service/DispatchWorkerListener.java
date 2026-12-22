package com.tomatolive.dispatch.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.tomatolive.dispatch.api.DispatchDtos.DispatchJobMessage;
import com.tomatolive.infrastructure.messaging.RabbitMqConfig;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "tomato.dispatch.worker-enabled",
    havingValue = "true",
    matchIfMissing = true)
public class DispatchWorkerListener {

  private static final Logger log = LoggerFactory.getLogger(DispatchWorkerListener.class);

  private final DispatchEngineService dispatchEngineService;
  private final ObjectMapper objectMapper;

  public DispatchWorkerListener(
      DispatchEngineService dispatchEngineService, ObjectMapper objectMapper) {
    this.dispatchEngineService = dispatchEngineService;
    this.objectMapper = objectMapper;
  }

  @RabbitListener(queues = RabbitMqConfig.DISPATCH_QUEUE)
  public void onDispatchMessage(Message message, Channel channel) throws IOException {
    long deliveryTag = message.getMessageProperties().getDeliveryTag();
    try {
      DispatchJobMessage job = objectMapper.readValue(message.getBody(), DispatchJobMessage.class);
      dispatchEngineService.processDispatchJob(job);
      channel.basicAck(deliveryTag, false);
    } catch (Exception ex) {
      log.error(
          "Dispatch worker failed processing message {}: {}",
          message.getMessageProperties().getMessageId(),
          ex.getMessage(),
          ex);
      // Reject without requeue so malformed/poison messages go to DLQ instead of infinite loops.
      channel.basicReject(deliveryTag, false);
    }
  }
}
