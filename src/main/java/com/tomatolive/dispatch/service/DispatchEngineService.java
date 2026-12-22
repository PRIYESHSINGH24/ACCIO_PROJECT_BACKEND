package com.tomatolive.dispatch.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.dispatch.api.DispatchDtos.AcceptOfferResponse;
import com.tomatolive.dispatch.api.DispatchDtos.DispatchJobMessage;
import com.tomatolive.dispatch.api.DispatchDtos.RiderOfferItem;
import com.tomatolive.dispatch.api.DispatchDtos.RiderOffersResponse;
import com.tomatolive.dispatch.domain.AssignmentStatus;
import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.domain.OrderAssignment;
import com.tomatolive.dispatch.domain.ReservationStatus;
import com.tomatolive.dispatch.domain.RiderCapacityReservation;
import com.tomatolive.dispatch.domain.RiderOffer;
import com.tomatolive.dispatch.repository.OrderAssignmentRepository;
import com.tomatolive.dispatch.repository.RiderCapacityReservationRepository;
import com.tomatolive.dispatch.repository.RiderOfferRepository;
import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.infrastructure.messaging.RabbitMqConfig;
import com.tomatolive.infrastructure.outbox.OutboxEvent;
import com.tomatolive.infrastructure.outbox.OutboxEventRepository;
import com.tomatolive.locations.service.NearbyRider;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.event.OrderStatusChangedEvent;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.orders.service.OrderService;
import com.tomatolive.restaurants.domain.Restaurant;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import com.tomatolive.riders.domain.Rider;
import com.tomatolive.riders.repository.RiderRepository;
import com.tomatolive.users.domain.RoleName;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DispatchEngineService {

  private static final Logger log = LoggerFactory.getLogger(DispatchEngineService.class);
  private static final int GEO_CANDIDATE_LIMIT = 50;

  private final OrderRepository orderRepository;
  private final RestaurantRepository restaurantRepository;
  private final RiderRepository riderRepository;
  private final RiderOfferRepository riderOfferRepository;
  private final RiderCapacityReservationRepository reservationRepository;
  private final OrderAssignmentRepository assignmentRepository;
  private final OrderEventRepository orderEventRepository;
  private final OutboxEventRepository outboxEventRepository;
  private final RiderLocationService locationService;
  private final RabbitTemplate rabbitTemplate;
  private final ApplicationEventPublisher eventPublisher;
  private final ObjectMapper objectMapper;
  private final TomatoProperties.DispatchProperties dispatchProps;
  private final TransactionTemplate transactionTemplate;

  public DispatchEngineService(
      OrderRepository orderRepository,
      RestaurantRepository restaurantRepository,
      RiderRepository riderRepository,
      RiderOfferRepository riderOfferRepository,
      RiderCapacityReservationRepository reservationRepository,
      OrderAssignmentRepository assignmentRepository,
      OrderEventRepository orderEventRepository,
      OutboxEventRepository outboxEventRepository,
      RiderLocationService locationService,
      RabbitTemplate rabbitTemplate,
      ApplicationEventPublisher eventPublisher,
      ObjectMapper objectMapper,
      TomatoProperties properties,
      PlatformTransactionManager transactionManager) {
    this.orderRepository = orderRepository;
    this.restaurantRepository = restaurantRepository;
    this.riderRepository = riderRepository;
    this.riderOfferRepository = riderOfferRepository;
    this.reservationRepository = reservationRepository;
    this.assignmentRepository = assignmentRepository;
    this.orderEventRepository = orderEventRepository;
    this.outboxEventRepository = outboxEventRepository;
    this.locationService = locationService;
    this.rabbitTemplate = rabbitTemplate;
    this.eventPublisher = eventPublisher;
    this.objectMapper = objectMapper;
    this.dispatchProps = properties.dispatch();
    this.transactionTemplate = new TransactionTemplate(transactionManager);
  }

  /**
   * Idempotent async dispatch entry point invoked by the RabbitMQ consumer. All correctness checks
   * (status, existing offer, active assignment, capacity) run in PostgreSQL.
   */
  @Transactional
  public DispatchOutcome processDispatchJob(DispatchJobMessage job) {
    UUID orderId = UUID.fromString(job.orderId());
    Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
    if (order == null) {
      log.warn("Dispatch skipped: order {} not found", orderId);
      return DispatchOutcome.SKIPPED;
    }
    if (order.getStatus() != OrderStatus.READY) {
      log.info("Dispatch skipped: order {} is in status {}", orderId, order.getStatus());
      return DispatchOutcome.SKIPPED;
    }
    if (order.getAssignedRiderId() != null
        || assignmentRepository.existsByOrderIdAndStatus(orderId, AssignmentStatus.ACTIVE)) {
      log.info("Dispatch skipped: order {} already assigned", orderId);
      return DispatchOutcome.SKIPPED;
    }
    if (riderOfferRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING).isPresent()) {
      log.info("Dispatch skipped (idempotent): order {} already has a PENDING offer", orderId);
      return DispatchOutcome.SKIPPED;
    }

    Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
    if (restaurant == null) {
      log.error(
          "Dispatch aborted: restaurant {} not found for order {}",
          order.getRestaurantId(),
          orderId);
      return DispatchOutcome.EXHAUSTED;
    }

    Set<UUID> excluded = new HashSet<>(riderOfferRepository.findPreviouslyOfferedRiderIds(orderId));
    if (job.excludedRiderIds() != null) {
      for (String id : job.excludedRiderIds()) {
        try {
          excluded.add(UUID.fromString(id));
        } catch (IllegalArgumentException ignored) {
          // Ignore malformed IDs in message metadata.
        }
      }
    }

    List<NearbyRider> candidates =
        locationService.findNearbyOnlineRiders(
            restaurant.getLat(),
            restaurant.getLng(),
            dispatchProps.radiusKm(),
            GEO_CANDIDATE_LIMIT);

    Instant dbNow = riderOfferRepository.currentDatabaseTime();

    for (NearbyRider candidate : candidates) {
      if (excluded.contains(candidate.riderId())) {
        continue;
      }

      // Lock the rider row so concurrent offers cannot overflow carrying capacity.
      Optional<Rider> riderOpt = riderRepository.findByIdForUpdate(candidate.riderId());
      if (riderOpt.isEmpty() || !riderOpt.get().isActive()) {
        continue;
      }
      Rider rider = riderOpt.get();

      long activeAssignments =
          assignmentRepository.countByRiderIdAndStatus(rider.getId(), AssignmentStatus.ACTIVE);
      long activeReservations =
          reservationRepository.countByRiderIdAndStatus(rider.getId(), ReservationStatus.RESERVED);
      if (activeAssignments + activeReservations >= rider.getMaxCapacity()) {
        continue;
      }

      BigDecimal distanceKm =
          BigDecimal.valueOf(candidate.distanceKm()).setScale(3, RoundingMode.HALF_UP);
      Instant expiresAt = dbNow.plusSeconds(dispatchProps.offerTtlSeconds());
      int attemptNumber = Math.max(1, job.attempt());

      RiderOffer offer =
          new RiderOffer(
              UUID.randomUUID(),
              orderId,
              rider.getId(),
              distanceKm,
              attemptNumber,
              expiresAt,
              dbNow);
      try {
        riderOfferRepository.saveAndFlush(offer);
      } catch (DataIntegrityViolationException ex) {
        // Unique partial index guarantees at most one PENDING offer per order even under races.
        log.info("Concurrent dispatch already created PENDING offer for order {}", orderId);
        return DispatchOutcome.SKIPPED;
      }

      reservationRepository.save(
          new RiderCapacityReservation(
              UUID.randomUUID(), offer.getId(), rider.getId(), orderId, dbNow));

      orderEventRepository.save(
          new OrderEvent(
              orderId,
              OrderStatus.READY.name(),
              OrderStatus.READY.name(),
              null,
              "SYSTEM_DISPATCH",
              "Offer " + offer.getId() + " sent to rider " + rider.getId(),
              toJson(
                  Map.of(
                      "offer_id", offer.getId().toString(),
                      "rider_id", rider.getId().toString(),
                      "distance_km", distanceKm,
                      "expires_at", expiresAt.toString())),
              dbNow));

      log.info(
          "Created offer {} for order {} -> rider {} (distance={}km, expiresAt={})",
          offer.getId(),
          orderId,
          rider.getId(),
          distanceKm,
          expiresAt);
      return DispatchOutcome.OFFERED;
    }

    // No eligible rider available right now — retry with bounded exponential backoff or DLQ.
    if (job.attempt() < dispatchProps.maxRetryAttempts()) {
      long delayMs =
          Math.min(
              30_000L,
              dispatchProps.retryBaseDelayMs()
                  * (1L << Math.min(Math.max(0, job.attempt() - 1), 5)));
      OutboxEvent retryEvent =
          new OutboxEvent(
              UUID.randomUUID(),
              OrderService.EVENT_ORDER_READY,
              "ORDER",
              orderId,
              toJson(
                  new DispatchJobMessage(
                      orderId.toString(),
                      order.getRestaurantId().toString(),
                      job.attempt() + 1,
                      excluded.stream().map(UUID::toString).toList())),
              dbNow);
      retryEvent.recordFailure(
          "No eligible riders available",
          dispatchProps.maxRetryAttempts() + 1,
          dbNow.plusMillis(delayMs));
      outboxEventRepository.save(retryEvent);
      log.info(
          "No eligible riders for order {}; scheduled retry attempt {} in {}ms",
          orderId,
          job.attempt() + 1,
          delayMs);
      return DispatchOutcome.RETRY_SCHEDULED;
    }

    log.error(
        "Dispatch exhausted for order {} after {} attempts; sending to DLQ",
        orderId,
        job.attempt());
    publishToDlq(job);
    return DispatchOutcome.EXHAUSTED;
  }

  @Transactional(readOnly = true)
  public RiderOffersResponse getPendingOffers(UUID riderId, AuthenticatedActor actor) {
    if (actor.role() != RoleName.ADMIN
        && !(actor.role() == RoleName.RIDER && actor.actorId().equals(riderId))) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Riders can only view their own offers");
    }

    List<RiderOfferItem> items =
        riderOfferRepository.findActivePendingOffersForRider(riderId).stream()
            .map(o -> new RiderOfferItem(o.getId().toString(), o.getOrderId().toString()))
            .toList();
    return new RiderOffersResponse(items);
  }

  /**
   * Accepts an offer atomically using deterministic lock ordering (order -> offer -> reservation)
   * and PostgreSQL server time NOW() so expired offers can NEVER be accepted.
   */
  public AcceptOfferResponse acceptOffer(UUID riderId, UUID offerId, AuthenticatedActor actor) {
    if (actor.role() != RoleName.ADMIN
        && !(actor.role() == RoleName.RIDER && actor.actorId().equals(riderId))) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Riders can only accept their own offers");
    }

    // Use TransactionTemplate so lazy expiry commits cleanly before throwing 409 (no
    // self-invocation proxy bypass).
    AcceptAttemptResult result =
        transactionTemplate.execute(status -> attemptAcceptInTransaction(riderId, offerId));
    if (result == null) {
      throw new DomainException(
          HttpStatus.INTERNAL_SERVER_ERROR, "ACCEPT_FAILED", "Offer acceptance failed");
    }
    if (result.error() != null) {
      throw result.error();
    }
    return result.response();
  }

  protected AcceptAttemptResult attemptAcceptInTransaction(UUID riderId, UUID offerId) {
    RiderOffer initialOffer = riderOfferRepository.findById(offerId).orElse(null);
    if (initialOffer == null) {
      return AcceptAttemptResult.fail(
          new DomainException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer not found"));
    }

    // Always lock order first to prevent deadlocks with cancellation/dispatch workers.
    Order order = orderRepository.findByIdForUpdate(initialOffer.getOrderId()).orElse(null);
    if (order == null) {
      return AcceptAttemptResult.fail(
          new DomainException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
    }

    RiderOffer offer = riderOfferRepository.findByIdForUpdate(offerId).orElse(null);
    if (offer == null) {
      return AcceptAttemptResult.fail(
          new DomainException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer not found"));
    }

    if (!offer.getRiderId().equals(riderId)) {
      return AcceptAttemptResult.fail(
          new DomainException(
              HttpStatus.FORBIDDEN, "FORBIDDEN", "Offer does not belong to this rider"));
    }

    if (offer.getStatus() != OfferStatus.PENDING) {
      return AcceptAttemptResult.fail(
          new DomainException(
              HttpStatus.CONFLICT,
              "OFFER_NOT_PENDING",
              "Offer cannot be accepted in status " + offer.getStatus()));
    }

    Instant dbNow = riderOfferRepository.currentDatabaseTime();
    if (!offer.getExpiresAt().isAfter(dbNow)) {
      // Commit lazy expiry + reservation release + re-dispatch before returning 409.
      expireOfferInternal(offer, order, dbNow);
      return AcceptAttemptResult.fail(
          new DomainException(
              HttpStatus.CONFLICT, "OFFER_EXPIRED", "Offer has expired and cannot be accepted"));
    }

    if (order.getStatus() != OrderStatus.READY
        || order.getAssignedRiderId() != null
        || assignmentRepository.existsByOrderIdAndStatus(order.getId(), AssignmentStatus.ACTIVE)) {
      offer.markCancelled(dbNow);
      riderOfferRepository.save(offer);
      releaseReservationOnce(offer.getId(), dbNow);
      return AcceptAttemptResult.fail(
          new DomainException(
              HttpStatus.CONFLICT,
              "ORDER_NOT_ASSIGNABLE",
              "Order is no longer available for assignment"));
    }

    RiderCapacityReservation reservation =
        reservationRepository.findByOfferIdForUpdate(offer.getId()).orElse(null);
    if (reservation == null || reservation.getStatus() != ReservationStatus.RESERVED) {
      return AcceptAttemptResult.fail(
          new DomainException(
              HttpStatus.CONFLICT,
              "RESERVATION_INVALID",
              "Capacity reservation is no longer active"));
    }

    offer.markAccepted(dbNow);
    riderOfferRepository.save(offer);

    reservation.convert(dbNow);
    reservationRepository.save(reservation);

    try {
      assignmentRepository.saveAndFlush(
          new OrderAssignment(UUID.randomUUID(), order.getId(), riderId, offer.getId(), dbNow));
    } catch (DataIntegrityViolationException ex) {
      throw new DomainException(
          HttpStatus.CONFLICT, "ORDER_ALREADY_ASSIGNED", "Order was already assigned");
    }

    order.assignRider(riderId, dbNow);
    orderRepository.save(order);

    OrderEvent event =
        orderEventRepository.save(
            new OrderEvent(
                order.getId(),
                OrderStatus.READY.name(),
                OrderStatus.READY.name(),
                riderId,
                RoleName.RIDER.name(),
                "Offer accepted and rider assigned",
                toJson(
                    Map.of("offer_id", offer.getId().toString(), "rider_id", riderId.toString())),
                dbNow));

    eventPublisher.publishEvent(
        new OrderStatusChangedEvent(
            event.getId(),
            order.getId(),
            order.getCustomerId(),
            OrderStatus.READY,
            OrderStatus.READY,
            dbNow));

    return AcceptAttemptResult.ok(
        new AcceptOfferResponse(
            offer.getId().toString(),
            order.getId().toString(),
            riderId.toString(),
            OfferStatus.ACCEPTED.name()));
  }

  @Transactional
  public int expireOverdueOffers(int batchSize) {
    List<RiderOffer> expiredOffers =
        riderOfferRepository.findExpiredPendingOffersForUpdate(batchSize);
    if (expiredOffers.isEmpty()) {
      return 0;
    }
    Instant dbNow = riderOfferRepository.currentDatabaseTime();
    int count = 0;
    for (RiderOffer offer : expiredOffers) {
      Order order = orderRepository.findByIdForUpdate(offer.getOrderId()).orElse(null);
      expireOfferInternal(offer, order, dbNow);
      count++;
    }
    return count;
  }

  private void expireOfferInternal(RiderOffer offer, Order order, Instant dbNow) {
    if (offer.getStatus() != OfferStatus.PENDING) {
      return;
    }
    offer.markExpired(dbNow);
    riderOfferRepository.save(offer);
    releaseReservationOnce(offer.getId(), dbNow);

    if (order != null
        && order.getStatus() == OrderStatus.READY
        && order.getAssignedRiderId() == null
        && !assignmentRepository.existsByOrderIdAndStatus(order.getId(), AssignmentStatus.ACTIVE)) {
      List<String> excluded =
          riderOfferRepository.findPreviouslyOfferedRiderIds(order.getId()).stream()
              .map(UUID::toString)
              .toList();
      outboxEventRepository.save(
          new OutboxEvent(
              UUID.randomUUID(),
              OrderService.EVENT_ORDER_READY,
              "ORDER",
              order.getId(),
              toJson(
                  new DispatchJobMessage(
                      order.getId().toString(),
                      order.getRestaurantId().toString(),
                      offer.getAttemptNumber() + 1,
                      excluded)),
              dbNow));
    }

    log.info(
        "Expired offer {} for order {} (rider={})",
        offer.getId(),
        offer.getOrderId(),
        offer.getRiderId());
  }

  private void releaseReservationOnce(UUID offerId, Instant dbNow) {
    reservationRepository
        .findByOfferIdForUpdate(offerId)
        .ifPresent(
            res -> {
              if (res.getStatus() == ReservationStatus.RESERVED) {
                res.release(dbNow);
                reservationRepository.save(res);
              }
            });
  }

  private void publishToDlq(DispatchJobMessage job) {
    try {
      rabbitTemplate.convertAndSend(
          RabbitMqConfig.DISPATCH_DLX, RabbitMqConfig.DISPATCH_DLQ_ROUTING_KEY, job);
    } catch (RuntimeException ex) {
      log.error("Failed to publish exhausted dispatch job for order {} to DLQ", job.orderId(), ex);
    }
  }

  private String toJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize dispatch JSON", ex);
    }
  }

  public enum DispatchOutcome {
    OFFERED,
    RETRY_SCHEDULED,
    SKIPPED,
    EXHAUSTED
  }

  protected record AcceptAttemptResult(AcceptOfferResponse response, DomainException error) {
    static AcceptAttemptResult ok(AcceptOfferResponse response) {
      return new AcceptAttemptResult(response, null);
    }

    static AcceptAttemptResult fail(DomainException error) {
      return new AcceptAttemptResult(null, error);
    }
  }
}
