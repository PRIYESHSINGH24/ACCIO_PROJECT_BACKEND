package com.tomatolive.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.actors.EvalActorDtos.Coordinates;
import com.tomatolive.actors.EvalActorDtos.EvalActorsRequest;
import com.tomatolive.actors.EvalActorDtos.EvalActorsResponse;
import com.tomatolive.actors.EvalActorService;
import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.dispatch.api.DispatchDtos.DispatchJobMessage;
import com.tomatolive.dispatch.domain.AssignmentStatus;
import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.domain.ReservationStatus;
import com.tomatolive.dispatch.domain.RiderOffer;
import com.tomatolive.dispatch.repository.OrderAssignmentRepository;
import com.tomatolive.dispatch.repository.RiderCapacityReservationRepository;
import com.tomatolive.dispatch.repository.RiderOfferRepository;
import com.tomatolive.dispatch.service.DispatchEngineService;
import com.tomatolive.locations.api.LocationDtos.UpdateLocationRequest;
import com.tomatolive.locations.service.RiderLocationService;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.users.domain.RoleName;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Real PostgreSQL + Redis + RabbitMQ concurrency tests verifying dispatch invariants. Runs via
 * maven-failsafe-plugin (`mvn verify`) when Docker is available.
 */
class DispatchConcurrencyIT extends AbstractIntegrationIT {

  @Autowired private EvalActorService evalActorService;
  @Autowired private RiderLocationService locationService;
  @Autowired private DispatchEngineService dispatchEngineService;
  @Autowired private OrderRepository orderRepository;
  @Autowired private RiderOfferRepository offerRepository;
  @Autowired private RiderCapacityReservationRepository reservationRepository;
  @Autowired private OrderAssignmentRepository assignmentRepository;

  @Test
  void duplicateDispatchMessagesCreateAtMostOnePendingOffer() throws Exception {
    EvalActorsResponse actors =
        evalActorService.createActors(
            new EvalActorsRequest(2, 1, 1, new Coordinates(12.9716, 77.5946), 2));

    UUID rider1 = UUID.fromString(actors.riders().get(0).id());
    UUID rider2 = UUID.fromString(actors.riders().get(1).id());
    UUID restaurantId = UUID.fromString(actors.restaurants().get(0).id());
    UUID customerId = UUID.fromString(actors.customers().get(0).id());

    locationService.updateLocation(
        rider1,
        new UpdateLocationRequest(12.9718, 77.5948, null, 1L),
        new AuthenticatedActor(UUID.randomUUID(), rider1, RoleName.RIDER));
    locationService.updateLocation(
        rider2,
        new UpdateLocationRequest(12.9725, 77.5955, null, 1L),
        new AuthenticatedActor(UUID.randomUUID(), rider2, RoleName.RIDER));

    Order order =
        new Order(
            UUID.randomUUID(),
            customerId,
            restaurantId,
            new BigDecimal("250.00"),
            "INR",
            12.98,
            77.60,
            "Test Addr",
            Instant.now());
    order.transitionTo(OrderStatus.READY, Instant.now());
    orderRepository.saveAndFlush(order);

    int threads = 8;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<DispatchEngineService.DispatchOutcome>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(
          pool.submit(
              () -> {
                start.await();
                return dispatchEngineService.processDispatchJob(
                    new DispatchJobMessage(
                        order.getId().toString(), restaurantId.toString(), 1, List.of()));
              }));
    }
    start.countDown();

    long offeredCount = 0;
    for (Future<DispatchEngineService.DispatchOutcome> f : futures) {
      if (f.get() == DispatchEngineService.DispatchOutcome.OFFERED) {
        offeredCount++;
      }
    }
    pool.shutdown();

    assertThat(offeredCount).isEqualTo(1L);
    assertThat(offerRepository.findByOrderIdAndStatus(order.getId(), OfferStatus.PENDING))
        .isPresent();
    assertThat(offerRepository.findByOrderIdOrderByCreatedAtAsc(order.getId())).hasSize(1);
  }

  @Test
  void concurrentOffersNeverExceedRiderCapacity() throws Exception {
    int capacity = 2;
    EvalActorsResponse actors =
        evalActorService.createActors(
            new EvalActorsRequest(1, 1, 1, new Coordinates(12.9716, 77.5946), capacity));

    UUID riderId = UUID.fromString(actors.riders().get(0).id());
    UUID restaurantId = UUID.fromString(actors.restaurants().get(0).id());
    UUID customerId = UUID.fromString(actors.customers().get(0).id());

    locationService.updateLocation(
        riderId,
        new UpdateLocationRequest(12.9717, 77.5947, null, 1L),
        new AuthenticatedActor(UUID.randomUUID(), riderId, RoleName.RIDER));

    int orderCount = 6;
    List<UUID> orderIds = new ArrayList<>();
    for (int i = 0; i < orderCount; i++) {
      Order o =
          new Order(
              UUID.randomUUID(),
              customerId,
              restaurantId,
              new BigDecimal("250.00"),
              "INR",
              12.98,
              77.60,
              "Addr " + i,
              Instant.now());
      o.transitionTo(OrderStatus.READY, Instant.now());
      orderRepository.saveAndFlush(o);
      orderIds.add(o.getId());
    }

    ExecutorService pool = Executors.newFixedThreadPool(orderCount);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<DispatchEngineService.DispatchOutcome>> futures = new ArrayList<>();
    for (UUID oid : orderIds) {
      futures.add(
          pool.submit(
              () -> {
                start.await();
                return dispatchEngineService.processDispatchJob(
                    new DispatchJobMessage(oid.toString(), restaurantId.toString(), 1, List.of()));
              }));
    }
    start.countDown();

    int offered = 0;
    for (Future<DispatchEngineService.DispatchOutcome> f : futures) {
      if (f.get() == DispatchEngineService.DispatchOutcome.OFFERED) {
        offered++;
      }
    }
    pool.shutdown();

    assertThat(offered).isEqualTo(capacity);
    long reserved =
        reservationRepository.countByRiderIdAndStatus(riderId, ReservationStatus.RESERVED);
    long active = assignmentRepository.countByRiderIdAndStatus(riderId, AssignmentStatus.ACTIVE);
    assertThat(reserved + active).isLessThanOrEqualTo(capacity);
  }

  @Test
  void concurrentAcceptOnSameOfferAllowsExactlyOneWinner() throws Exception {
    EvalActorsResponse actors =
        evalActorService.createActors(
            new EvalActorsRequest(1, 1, 1, new Coordinates(12.9716, 77.5946), 2));

    UUID riderId = UUID.fromString(actors.riders().get(0).id());
    UUID restaurantId = UUID.fromString(actors.restaurants().get(0).id());
    UUID customerId = UUID.fromString(actors.customers().get(0).id());
    AuthenticatedActor riderActor =
        new AuthenticatedActor(UUID.randomUUID(), riderId, RoleName.RIDER);

    locationService.updateLocation(
        riderId, new UpdateLocationRequest(12.9717, 77.5947, null, 1L), riderActor);

    Order order =
        new Order(
            UUID.randomUUID(),
            customerId,
            restaurantId,
            new BigDecimal("250.00"),
            "INR",
            12.98,
            77.60,
            "Addr",
            Instant.now());
    order.transitionTo(OrderStatus.READY, Instant.now());
    orderRepository.saveAndFlush(order);

    dispatchEngineService.processDispatchJob(
        new DispatchJobMessage(order.getId().toString(), restaurantId.toString(), 1, List.of()));
    RiderOffer offer =
        offerRepository.findByOrderIdAndStatus(order.getId(), OfferStatus.PENDING).orElseThrow();

    ExecutorService pool = Executors.newFixedThreadPool(4);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();

    List<Callable<Void>> tasks = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      tasks.add(
          () -> {
            start.await();
            try {
              dispatchEngineService.acceptOffer(riderId, offer.getId(), riderActor);
              winners.incrementAndGet();
            } catch (Exception ex) {
              conflicts.incrementAndGet();
            }
            return null;
          });
    }
    List<Future<Void>> futures = new ArrayList<>();
    for (Callable<Void> task : tasks) {
      futures.add(pool.submit(task));
    }
    start.countDown();
    for (Future<Void> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertThat(winners.get()).isEqualTo(1);
    assertThat(conflicts.get()).isEqualTo(3);
    assertThat(assignmentRepository.countByRiderIdAndStatus(riderId, AssignmentStatus.ACTIVE))
        .isEqualTo(1L);
  }
}
