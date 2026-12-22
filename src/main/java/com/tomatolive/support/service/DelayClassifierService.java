package com.tomatolive.support.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.domain.RiderOffer;
import com.tomatolive.dispatch.repository.RiderOfferRepository;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.locations.service.RiderLocationSnapshot;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.support.domain.DelayClassification;
import com.tomatolive.support.domain.DelayReason;
import com.tomatolive.support.repository.DelayClassificationRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DelayClassifierService {

  private final RiderOfferRepository offerRepository;
  private final RiderLocationService locationService;
  private final DelayClassificationRepository classificationRepository;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public DelayClassifierService(
      RiderOfferRepository offerRepository,
      RiderLocationService locationService,
      DelayClassificationRepository classificationRepository,
      ObjectMapper objectMapper,
      Clock clock) {
    this.offerRepository = offerRepository;
    this.locationService = locationService;
    this.classificationRepository = classificationRepository;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Transactional
  public DelayClassificationResult classifyAndPersist(Order order) {
    Instant now = Instant.now(clock);
    Map<String, Object> evidence = new LinkedHashMap<>();
    evidence.put("order_status", order.getStatus().name());

    DelayReason reason = DelayReason.UNKNOWN;
    BigDecimal confidence = new BigDecimal("0.300");

    if (order.getStatus() == OrderStatus.PAYMENT_PENDING) {
      long waitingMinutes = Duration.between(order.getCreatedAt(), now).toMinutes();
      evidence.put("waiting_for_payment_minutes", waitingMinutes);
      if (waitingMinutes >= 2) {
        reason = DelayReason.PAYMENT_DELAY;
        confidence = new BigDecimal("0.950");
      }
    } else if (order.getStatus() == OrderStatus.PLACED
        || order.getStatus() == OrderStatus.ACCEPTED) {
      Instant refTime =
          order.getStatus() == OrderStatus.ACCEPTED && order.getAcceptedAt() != null
              ? order.getAcceptedAt()
              : (order.getPlacedAt() != null ? order.getPlacedAt() : order.getCreatedAt());
      long prepMinutes = Duration.between(refTime, now).toMinutes();
      evidence.put("minutes_in_status", prepMinutes);
      if ((order.getStatus() == OrderStatus.PLACED && prepMinutes >= 5)
          || (order.getStatus() == OrderStatus.ACCEPTED && prepMinutes >= 15)) {
        reason = DelayReason.RESTAURANT_PREPARATION;
        confidence = new BigDecimal("0.850");
      }
    } else if (order.getStatus() == OrderStatus.READY && order.getAssignedRiderId() == null) {
      List<RiderOffer> offers = offerRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
      long expiredCount = offers.stream().filter(o -> o.getStatus() == OfferStatus.EXPIRED).count();
      Instant refTime = order.getReadyAt() != null ? order.getReadyAt() : order.getUpdatedAt();
      long readyWaitMinutes = Duration.between(refTime, now).toMinutes();
      evidence.put("total_offers", offers.size());
      evidence.put("expired_offers", expiredCount);
      evidence.put("minutes_waiting_for_rider", readyWaitMinutes);

      if (offers.size() >= 3) {
        reason = DelayReason.HIGH_DEMAND;
        confidence = new BigDecimal("0.800");
      } else if (expiredCount >= 1 || readyWaitMinutes >= 2) {
        reason = DelayReason.RIDER_UNAVAILABLE;
        confidence = new BigDecimal("0.850");
      }
    } else if (order.getAssignedRiderId() != null
        && (order.getStatus() == OrderStatus.READY || order.getStatus() == OrderStatus.PICKED_UP)) {
      Optional<RiderLocationSnapshot> locOpt =
          locationService.getLatestLocation(order.getAssignedRiderId());
      if (locOpt.isEmpty() || locOpt.get().stale()) {
        evidence.put("location_present", locOpt.isPresent());
        locOpt.ifPresent(l -> evidence.put("last_location_at", l.updatedAt().toString()));
        reason = DelayReason.LOCATION_STALE;
        confidence = new BigDecimal("0.900");
      } else if (order.getStatus() == OrderStatus.PICKED_UP) {
        RiderLocationSnapshot loc = locOpt.get();
        Instant pickedRef =
            order.getPickedUpAt() != null ? order.getPickedUpAt() : order.getUpdatedAt();
        long transitMinutes = Duration.between(pickedRef, now).toMinutes();
        evidence.put("transit_minutes", transitMinutes);
        evidence.put("rider_speed_kmh", loc.speedKmh());
        if ((loc.speedKmh() != null && loc.speedKmh() < 15.0) || transitMinutes >= 25) {
          reason = DelayReason.TRAFFIC_ESTIMATE;
          confidence = new BigDecimal("0.650");
        }
      }
    }

    String evidenceJson;
    try {
      evidenceJson = objectMapper.writeValueAsString(evidence);
    } catch (JsonProcessingException ex) {
      evidenceJson = "{}";
    }

    classificationRepository.save(
        new DelayClassification(
            UUID.randomUUID(), order.getId(), reason, evidenceJson, confidence, now));

    return new DelayClassificationResult(reason, evidence, confidence, now);
  }

  public record DelayClassificationResult(
      DelayReason reason,
      Map<String, Object> evidence,
      BigDecimal confidence,
      Instant classifiedAt) {}
}
