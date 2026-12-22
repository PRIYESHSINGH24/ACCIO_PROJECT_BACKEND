package com.tomatolive.tracking.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.infrastructure.config.TomatoProperties;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Manages local SSE connections for this instance. Cross-instance fan-out is performed via Redis
 * Pub/Sub so multiple application instances remain stateless with respect to events.
 */
@Service
public class SseEmitterRegistry {

  private static final Logger log = LoggerFactory.getLogger(SseEmitterRegistry.class);
  private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;

  private final ConcurrentHashMap<UUID, Set<SseEmitter>> emittersByOrder =
      new ConcurrentHashMap<>();
  private final ObjectMapper objectMapper;
  private final long heartbeatMs;

  public SseEmitterRegistry(ObjectMapper objectMapper, TomatoProperties properties) {
    this.objectMapper = objectMapper;
    this.heartbeatMs = properties.tracking().sseHeartbeatMs();
  }

  public SseEmitter register(UUID orderId) {
    SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
    emittersByOrder.computeIfAbsent(orderId, k -> new CopyOnWriteArraySet<>()).add(emitter);

    Runnable cleanup = () -> remove(orderId, emitter);
    emitter.onCompletion(cleanup);
    emitter.onTimeout(cleanup);
    emitter.onError(ex -> cleanup.run());
    return emitter;
  }

  public void send(
      SseEmitter emitter, UUID orderId, String eventName, String eventId, Object data) {
    try {
      SseEmitter.SseEventBuilder builder = SseEmitter.event().name(eventName);
      if (eventId != null) {
        builder.id(eventId);
      }
      builder.data(objectMapper.writeValueAsString(data));
      emitter.send(builder);
    } catch (IOException | IllegalStateException ex) {
      remove(orderId, emitter);
    }
  }

  public void broadcast(TrackingEventMessage message) {
    Set<SseEmitter> emitters = emittersByOrder.get(message.orderId());
    if (emitters == null || emitters.isEmpty()) {
      return;
    }
    String payload;
    try {
      payload = objectMapper.writeValueAsString(message);
    } catch (JsonProcessingException ex) {
      log.warn("Failed to serialize tracking event for order {}", message.orderId(), ex);
      return;
    }
    for (SseEmitter emitter : emitters) {
      try {
        SseEmitter.SseEventBuilder builder =
            SseEmitter.event().name(message.eventType()).data(payload);
        if (message.eventId() != null) {
          builder.id(Long.toString(message.eventId()));
        }
        emitter.send(builder);
      } catch (IOException | IllegalStateException ex) {
        remove(message.orderId(), emitter);
      }
    }
  }

  @Scheduled(fixedDelayString = "${tomato.tracking.sse-heartbeat-ms:15000}")
  public void sendHeartbeats() {
    if (emittersByOrder.isEmpty()) {
      return;
    }
    emittersByOrder.forEach(
        (orderId, emitters) -> {
          for (SseEmitter emitter : emitters) {
            try {
              emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException ex) {
              remove(orderId, emitter);
            }
          }
        });
  }

  public long getHeartbeatMs() {
    return heartbeatMs;
  }

  private void remove(UUID orderId, SseEmitter emitter) {
    Set<SseEmitter> emitters = emittersByOrder.get(orderId);
    if (emitters != null) {
      emitters.remove(emitter);
      if (emitters.isEmpty()) {
        emittersByOrder.remove(orderId, emitters);
      }
    }
  }
}
