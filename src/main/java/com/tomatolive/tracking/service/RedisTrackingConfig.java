package com.tomatolive.tracking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisTrackingConfig {

  private static final Logger log = LoggerFactory.getLogger(RedisTrackingConfig.class);

  @Bean
  public RedisMessageListenerContainer trackingListenerContainer(
      RedisConnectionFactory connectionFactory,
      SseEmitterRegistry emitterRegistry,
      ObjectMapper objectMapper) {
    RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    container.setConnectionFactory(connectionFactory);
    MessageListener listener =
        (Message message, byte[] pattern) -> {
          try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            TrackingEventMessage event = objectMapper.readValue(json, TrackingEventMessage.class);
            emitterRegistry.broadcast(event);
          } catch (Exception ex) {
            log.warn("Failed to process tracking Pub/Sub message", ex);
          }
        };
    container.addMessageListener(listener, new ChannelTopic(TrackingEventPublisher.REDIS_CHANNEL));
    return container;
  }
}
