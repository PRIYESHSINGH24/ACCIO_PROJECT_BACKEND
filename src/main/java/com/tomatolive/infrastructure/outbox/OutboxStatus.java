package com.tomatolive.infrastructure.outbox;

public enum OutboxStatus {
  PENDING,
  PUBLISHED,
  FAILED,
  DEAD_LETTER
}
