package com.tomatolive.orders.service;

import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.domain.OrderStatus;
import com.tomatolive.users.domain.RoleName;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class OrderStateMachine {

  private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS =
      new EnumMap<>(OrderStatus.class);

  static {
    ALLOWED_TRANSITIONS.put(
        OrderStatus.PAYMENT_PENDING, EnumSet.of(OrderStatus.PLACED, OrderStatus.CANCELLED));
    ALLOWED_TRANSITIONS.put(
        OrderStatus.PLACED, EnumSet.of(OrderStatus.ACCEPTED, OrderStatus.CANCELLED));
    ALLOWED_TRANSITIONS.put(
        OrderStatus.ACCEPTED, EnumSet.of(OrderStatus.READY, OrderStatus.CANCELLED));
    ALLOWED_TRANSITIONS.put(
        OrderStatus.READY, EnumSet.of(OrderStatus.PICKED_UP, OrderStatus.CANCELLED));
    ALLOWED_TRANSITIONS.put(OrderStatus.PICKED_UP, EnumSet.of(OrderStatus.DELIVERED));
    ALLOWED_TRANSITIONS.put(OrderStatus.DELIVERED, EnumSet.noneOf(OrderStatus.class));
    ALLOWED_TRANSITIONS.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
  }

  public void validateHttpTransition(Order order, OrderStatus target, AuthenticatedActor actor) {
    // First ensure the actor is even allowed to access this order at all.
    if (!canAccessOrder(order, actor)) {
      throw new DomainException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Not authorized to modify this order");
    }

    OrderStatus current = order.getStatus();

    // Check legal state machine edge (returns 409 for illegal/terminal transitions).
    Set<OrderStatus> nextAllowed = ALLOWED_TRANSITIONS.getOrDefault(current, Set.of());
    if (!nextAllowed.contains(target)) {
      throw new DomainException(
          HttpStatus.CONFLICT,
          "ILLEGAL_STATE_TRANSITION",
          "Cannot transition order from " + current + " to " + target);
    }

    // PAYMENT_PENDING -> PLACED may only occur via verified payment webhook, never HTTP status API.
    if (current == OrderStatus.PAYMENT_PENDING && target == OrderStatus.PLACED) {
      throw new DomainException(
          HttpStatus.CONFLICT,
          "PAYMENT_REQUIRED",
          "Order can only move to PLACED after verified payment webhook");
    }

    // Enforce role/actor authority for the specific transition (returns 403).
    if (actor.role() == RoleName.ADMIN) {
      return;
    }

    switch (target) {
      case ACCEPTED, READY -> {
        if (actor.role() != RoleName.RESTAURANT
            || !order.getRestaurantId().equals(actor.actorId())) {
          throw new DomainException(
              HttpStatus.FORBIDDEN,
              "FORBIDDEN",
              "Only the owning restaurant can move order to " + target);
        }
      }
      case PICKED_UP, DELIVERED -> {
        if (actor.role() != RoleName.RIDER
            || order.getAssignedRiderId() == null
            || !order.getAssignedRiderId().equals(actor.actorId())) {
          throw new DomainException(
              HttpStatus.FORBIDDEN,
              "FORBIDDEN",
              "Only the assigned rider can move order to " + target);
        }
      }
      case CANCELLED -> validateCancellationAuthority(order, current, actor);
      default ->
          throw new DomainException(
              HttpStatus.FORBIDDEN, "FORBIDDEN", "Unauthorized order status transition");
    }
  }

  public void validatePaymentPlacement(Order order) {
    if (order.getStatus() != OrderStatus.PAYMENT_PENDING) {
      throw new DomainException(
          HttpStatus.CONFLICT,
          "ILLEGAL_STATE_TRANSITION",
          "Cannot mark order PLACED from status " + order.getStatus());
    }
  }

  public boolean canAccessOrder(Order order, AuthenticatedActor actor) {
    return switch (actor.role()) {
      case ADMIN -> true;
      case CUSTOMER -> order.getCustomerId().equals(actor.actorId());
      case RESTAURANT -> order.getRestaurantId().equals(actor.actorId());
      case RIDER ->
          order.getAssignedRiderId() != null && order.getAssignedRiderId().equals(actor.actorId());
    };
  }

  private void validateCancellationAuthority(
      Order order, OrderStatus current, AuthenticatedActor actor) {
    boolean allowed =
        switch (current) {
          case PAYMENT_PENDING ->
              actor.role() == RoleName.CUSTOMER && order.getCustomerId().equals(actor.actorId());
          case PLACED, ACCEPTED ->
              (actor.role() == RoleName.CUSTOMER && order.getCustomerId().equals(actor.actorId()))
                  || (actor.role() == RoleName.RESTAURANT
                      && order.getRestaurantId().equals(actor.actorId()));
          case READY -> false; // Only ADMIN may cancel after food is READY.
          default -> false;
        };
    if (!allowed) {
      throw new DomainException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Actor is not authorized to cancel this order in status " + current);
    }
  }
}
