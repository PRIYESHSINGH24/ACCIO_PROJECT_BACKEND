package com.tomatolive.orders.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.users.domain.RoleName;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OrderStateMachineTest {

  private final OrderStateMachine sm = new OrderStateMachine();
  private final Instant now = Instant.parse("2026-12-23T00:00:00Z");

  private final UUID customerId = UUID.randomUUID();
  private final UUID otherCustomerId = UUID.randomUUID();
  private final UUID restaurantId = UUID.randomUUID();
  private final UUID riderId = UUID.randomUUID();
  private final UUID otherRiderId = UUID.randomUUID();

  private Order newOrder(OrderStatus status) {
    Order order =
        new Order(
            UUID.randomUUID(),
            customerId,
            restaurantId,
            new BigDecimal("250.00"),
            "INR",
            12.9716,
            77.5946,
            "MG Road",
            now);
    if (status != OrderStatus.PAYMENT_PENDING) {
      order.transitionTo(status, now);
    }
    return order;
  }

  @Test
  void blocksDirectHttpPaymentPlacement() {
    Order order = newOrder(OrderStatus.PAYMENT_PENDING);
    AuthenticatedActor admin =
        new AuthenticatedActor(UUID.randomUUID(), UUID.randomUUID(), RoleName.ADMIN);

    assertThatThrownBy(() -> sm.validateHttpTransition(order, OrderStatus.PLACED, admin))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.CONFLICT);
  }

  @Test
  void allowsRestaurantToAcceptAndReadyPlacedOrder() {
    Order order = newOrder(OrderStatus.PLACED);
    AuthenticatedActor restaurant =
        new AuthenticatedActor(UUID.randomUUID(), restaurantId, RoleName.RESTAURANT);

    assertThatCode(() -> sm.validateHttpTransition(order, OrderStatus.ACCEPTED, restaurant))
        .doesNotThrowAnyException();

    order.transitionTo(OrderStatus.ACCEPTED, now);
    assertThatCode(() -> sm.validateHttpTransition(order, OrderStatus.READY, restaurant))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsCustomerAttemptingRestaurantTransitionWith403() {
    Order order = newOrder(OrderStatus.PLACED);
    AuthenticatedActor customer =
        new AuthenticatedActor(UUID.randomUUID(), customerId, RoleName.CUSTOMER);

    assertThatThrownBy(() -> sm.validateHttpTransition(order, OrderStatus.ACCEPTED, customer))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void rejectsCrossCustomerAccessWith403() {
    Order order = newOrder(OrderStatus.PLACED);
    AuthenticatedActor otherCustomer =
        new AuthenticatedActor(UUID.randomUUID(), otherCustomerId, RoleName.CUSTOMER);

    assertThatThrownBy(() -> sm.validateHttpTransition(order, OrderStatus.CANCELLED, otherCustomer))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void allowsOnlyAssignedRiderToPickUpAndDeliver() {
    Order order = newOrder(OrderStatus.READY);
    order.assignRider(riderId, now);

    AuthenticatedActor assigned =
        new AuthenticatedActor(UUID.randomUUID(), riderId, RoleName.RIDER);
    AuthenticatedActor other =
        new AuthenticatedActor(UUID.randomUUID(), otherRiderId, RoleName.RIDER);

    assertThatCode(() -> sm.validateHttpTransition(order, OrderStatus.PICKED_UP, assigned))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> sm.validateHttpTransition(order, OrderStatus.PICKED_UP, other))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.FORBIDDEN);

    order.transitionTo(OrderStatus.PICKED_UP, now);
    assertThatCode(() -> sm.validateHttpTransition(order, OrderStatus.DELIVERED, assigned))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsCancellingDeliveredOrderWith409() {
    Order order = newOrder(OrderStatus.DELIVERED);
    order.assignRider(riderId, now);
    AuthenticatedActor admin =
        new AuthenticatedActor(UUID.randomUUID(), UUID.randomUUID(), RoleName.ADMIN);

    assertThatThrownBy(() -> sm.validateHttpTransition(order, OrderStatus.CANCELLED, admin))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.CONFLICT);
  }
}
