package com.tomatolive.orders.domain;

public enum OrderStatus {
  PAYMENT_PENDING,
  PLACED,
  ACCEPTED,
  READY,
  PICKED_UP,
  DELIVERED,
  CANCELLED
}
