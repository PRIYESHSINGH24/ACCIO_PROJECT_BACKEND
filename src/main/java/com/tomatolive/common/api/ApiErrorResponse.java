package com.tomatolive.common.api;

import java.time.Instant;
import java.util.Map;

public record ApiErrorResponse(
    String code, String message, String path, Instant timestamp, Map<String, String> details) {

  public ApiErrorResponse(String code, String message, String path, Instant timestamp) {
    this(code, message, path, timestamp, Map.of());
  }
}
