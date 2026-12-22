package com.tomatolive.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

class GlobalExceptionHandlerTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-23T00:00:00Z");

  private final GlobalExceptionHandler handler =
      new GlobalExceptionHandler(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

  @Test
  void mapsAccessDeniedTo403WithStandardEnvelope() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/123");

    ResponseEntity<ApiErrorResponse> response =
        handler.handleAccessDenied(new AccessDeniedException("denied"), request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo("FORBIDDEN");
    assertThat(response.getBody().path()).isEqualTo("/api/orders/123");
    assertThat(response.getBody().timestamp()).isEqualTo(FIXED_NOW);
  }

  @Test
  void mapsResponseStatusConflictTo409() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders/123/status");

    ResponseEntity<ApiErrorResponse> response =
        handler.handleResponseStatus(
            new ResponseStatusException(HttpStatus.CONFLICT, "Illegal transition"), request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo("CONFLICT");
    assertThat(response.getBody().message()).isEqualTo("Illegal transition");
  }

  @Test
  void hidesInternalDetailsOnUnexpectedException() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/123");

    ResponseEntity<ApiErrorResponse> response =
        handler.handleUnexpected(new RuntimeException("sensitive sql error"), request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
    assertThat(response.getBody().message()).doesNotContain("sql");
  }
}
