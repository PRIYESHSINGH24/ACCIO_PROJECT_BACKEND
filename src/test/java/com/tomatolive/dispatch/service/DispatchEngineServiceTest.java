package com.tomatolive.dispatch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.dispatch.api.DispatchDtos.DispatchJobMessage;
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
import com.tomatolive.infrastructure.outbox.OutboxEvent;
import com.tomatolive.infrastructure.outbox.OutboxEventRepository;
import com.tomatolive.locations.service.NearbyRider;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderEvent;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.repository.OrderEventRepository;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.restaurants.domain.Restaurant;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import com.tomatolive.riders.domain.Rider;
import com.tomatolive.riders.repository.RiderRepository;
import com.tomatolive.users.domain.Role;
import com.tomatolive.users.domain.RoleName;
import com.tomatolive.users.domain.UserAccount;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class DispatchEngineServiceTest {

  private final OrderRepository orderRepo = mock(OrderRepository.class);
  private final RestaurantRepository restaurantRepo = mock(RestaurantRepository.class);
  private final RiderRepository riderRepo = mock(RiderRepository.class);
  private final RiderOfferRepository offerRepo = mock(RiderOfferRepository.class);
  private final RiderCapacityReservationRepository resRepo =
      mock(RiderCapacityReservationRepository.class);
  private final OrderAssignmentRepository assignmentRepo = mock(OrderAssignmentRepository.class);
  private final OrderEventRepository eventRepo = mock(OrderEventRepository.class);
  private final OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
  private final RiderLocationService locationService = mock(RiderLocationService.class);
  private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
  private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

  private DispatchEngineService service;
  private final Instant dbNow = Instant.parse("2026-12-23T01:00:00Z");

  @BeforeEach
  void setUp() {
    when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    when(eventRepo.save(any(OrderEvent.class))).thenAnswer(inv -> inv.getArgument(0));
    when(offerRepo.currentDatabaseTime()).thenReturn(dbNow);

    TomatoProperties props =
        new TomatoProperties(
            new TomatoProperties.JwtProperties(
                "jwt-secret-key-at-least-32-bytes-long-abc",
                "tomato-live",
                "tomato-live-api",
                3600),
            new TomatoProperties.PaymentProperties("whsec_test", 300),
            new TomatoProperties.EvalProperties(false),
            new TomatoProperties.DispatchProperties(5.0, 30, 60, 5, 1000, true),
            new TomatoProperties.TrackingProperties(new BigDecimal("24.0"), 60, 15000),
            new TomatoProperties.AiProperties("deterministic", ""));

    service =
        new DispatchEngineService(
            orderRepo,
            restaurantRepo,
            riderRepo,
            offerRepo,
            resRepo,
            assignmentRepo,
            eventRepo,
            outboxRepo,
            locationService,
            rabbitTemplate,
            publisher,
            new ObjectMapper(),
            props,
            txManager);
  }

  private Order readyOrder(UUID orderId, UUID restaurantId) {
    Order order =
        new Order(
            orderId,
            UUID.randomUUID(),
            restaurantId,
            new BigDecimal("250.00"),
            "INR",
            12.97,
            77.59,
            "Addr",
            dbNow);
    order.transitionTo(OrderStatus.READY, dbNow);
    return order;
  }

  private Rider rider(UUID id, int capacity) {
    UserAccount user =
        new UserAccount(
            UUID.randomUUID(),
            "r@" + id + ".local",
            null,
            new Role((short) 3, RoleName.RIDER),
            true,
            dbNow);
    return new Rider(id, user, "Rider", capacity, true, dbNow);
  }

  @Test
  void skipsFullRiderAndOffersToNextNearestEligibleRider() {
    UUID orderId = UUID.randomUUID();
    UUID restaurantId = UUID.randomUUID();
    UUID fullRiderId = UUID.randomUUID();
    UUID freeRiderId = UUID.randomUUID();

    UserAccount restUser =
        new UserAccount(
            UUID.randomUUID(),
            "rest@local",
            null,
            new Role((short) 2, RoleName.RESTAURANT),
            true,
            dbNow);
    Restaurant restaurant =
        new Restaurant(restaurantId, restUser, "Rest", 12.97, 77.59, true, dbNow);

    when(orderRepo.findByIdForUpdate(orderId))
        .thenReturn(Optional.of(readyOrder(orderId, restaurantId)));
    when(assignmentRepo.existsByOrderIdAndStatus(orderId, AssignmentStatus.ACTIVE))
        .thenReturn(false);
    when(offerRepo.findByOrderIdAndStatus(orderId, OfferStatus.PENDING))
        .thenReturn(Optional.empty());
    when(restaurantRepo.findById(restaurantId)).thenReturn(Optional.of(restaurant));
    when(offerRepo.findPreviouslyOfferedRiderIds(orderId)).thenReturn(List.of());
    when(locationService.findNearbyOnlineRiders(12.97, 77.59, 5.0, 50))
        .thenReturn(List.of(new NearbyRider(fullRiderId, 0.5), new NearbyRider(freeRiderId, 1.2)));

    when(riderRepo.findByIdForUpdate(fullRiderId)).thenReturn(Optional.of(rider(fullRiderId, 2)));
    when(assignmentRepo.countByRiderIdAndStatus(fullRiderId, AssignmentStatus.ACTIVE))
        .thenReturn(1L);
    when(resRepo.countByRiderIdAndStatus(fullRiderId, ReservationStatus.RESERVED)).thenReturn(1L);

    when(riderRepo.findByIdForUpdate(freeRiderId)).thenReturn(Optional.of(rider(freeRiderId, 2)));
    when(assignmentRepo.countByRiderIdAndStatus(freeRiderId, AssignmentStatus.ACTIVE))
        .thenReturn(1L);
    when(resRepo.countByRiderIdAndStatus(freeRiderId, ReservationStatus.RESERVED)).thenReturn(0L);

    DispatchEngineService.DispatchOutcome outcome =
        service.processDispatchJob(
            new DispatchJobMessage(orderId.toString(), restaurantId.toString(), 1, List.of()));

    assertThat(outcome).isEqualTo(DispatchEngineService.DispatchOutcome.OFFERED);
    verify(offerRepo).saveAndFlush(any(RiderOffer.class));
    verify(resRepo).save(any(RiderCapacityReservation.class));
  }

  @Test
  void rejectsExpiredOfferEvenBeforeExpiryWorkerRunsAndReleasesReservation() {
    UUID orderId = UUID.randomUUID();
    UUID restaurantId = UUID.randomUUID();
    UUID riderId = UUID.randomUUID();
    UUID offerId = UUID.randomUUID();

    Order order = readyOrder(orderId, restaurantId);
    // expiresAt is 1 second BEFORE dbNow!
    RiderOffer expiredOffer =
        new RiderOffer(
            offerId,
            orderId,
            riderId,
            new BigDecimal("1.000"),
            1,
            dbNow.minusSeconds(1),
            dbNow.minusSeconds(31));
    RiderCapacityReservation reservation =
        new RiderCapacityReservation(
            UUID.randomUUID(), offerId, riderId, orderId, dbNow.minusSeconds(31));

    when(offerRepo.findById(offerId)).thenReturn(Optional.of(expiredOffer));
    when(offerRepo.findByIdForUpdate(offerId)).thenReturn(Optional.of(expiredOffer));
    when(orderRepo.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
    when(resRepo.findByOfferIdForUpdate(offerId)).thenReturn(Optional.of(reservation));
    when(assignmentRepo.existsByOrderIdAndStatus(orderId, AssignmentStatus.ACTIVE))
        .thenReturn(false);
    when(offerRepo.findPreviouslyOfferedRiderIds(orderId)).thenReturn(List.of(riderId));

    AuthenticatedActor actor = new AuthenticatedActor(UUID.randomUUID(), riderId, RoleName.RIDER);

    assertThatThrownBy(() -> service.acceptOffer(riderId, offerId, actor))
        .isInstanceOf(DomainException.class)
        .extracting("code")
        .isEqualTo("OFFER_EXPIRED");

    assertThat(expiredOffer.getStatus()).isEqualTo(OfferStatus.EXPIRED);
    assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
    verify(outboxRepo).save(any(OutboxEvent.class));
    verify(assignmentRepo, never()).saveAndFlush(any(OrderAssignment.class));
    verify(txManager).commit(any(TransactionStatus.class));
  }

  @Test
  void acceptsValidOfferAtomicallyAndConvertsReservation() {
    UUID orderId = UUID.randomUUID();
    UUID restaurantId = UUID.randomUUID();
    UUID riderId = UUID.randomUUID();
    UUID offerId = UUID.randomUUID();

    Order order = readyOrder(orderId, restaurantId);
    RiderOffer offer =
        new RiderOffer(
            offerId,
            orderId,
            riderId,
            new BigDecimal("0.800"),
            1,
            dbNow.plusSeconds(15),
            dbNow.minusSeconds(15));
    RiderCapacityReservation reservation =
        new RiderCapacityReservation(
            UUID.randomUUID(), offerId, riderId, orderId, dbNow.minusSeconds(15));

    when(offerRepo.findById(offerId)).thenReturn(Optional.of(offer));
    when(offerRepo.findByIdForUpdate(offerId)).thenReturn(Optional.of(offer));
    when(orderRepo.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
    when(resRepo.findByOfferIdForUpdate(offerId)).thenReturn(Optional.of(reservation));
    when(assignmentRepo.existsByOrderIdAndStatus(orderId, AssignmentStatus.ACTIVE))
        .thenReturn(false);

    AuthenticatedActor actor = new AuthenticatedActor(UUID.randomUUID(), riderId, RoleName.RIDER);
    var response = service.acceptOffer(riderId, offerId, actor);

    assertThat(response.status()).isEqualTo("ACCEPTED");
    assertThat(offer.getStatus()).isEqualTo(OfferStatus.ACCEPTED);
    assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONVERTED);
    assertThat(order.getAssignedRiderId()).isEqualTo(riderId);
    verify(assignmentRepo).saveAndFlush(any(OrderAssignment.class));
  }

  @Test
  void rejectsCrossRiderAcceptanceWith403() {
    UUID riderId = UUID.randomUUID();
    UUID otherRiderId = UUID.randomUUID();
    AuthenticatedActor otherActor =
        new AuthenticatedActor(UUID.randomUUID(), otherRiderId, RoleName.RIDER);

    assertThatThrownBy(() -> service.acceptOffer(riderId, UUID.randomUUID(), otherActor))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.FORBIDDEN);
  }
}
