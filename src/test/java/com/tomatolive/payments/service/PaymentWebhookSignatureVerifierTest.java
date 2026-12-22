package com.tomatolive.payments.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tomatolive.common.exception.DomainException;
import com.tomatolive.infrastructure.config.TomatoProperties;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PaymentWebhookSignatureVerifierTest {

  private static final String SECRET = "whsec_unit_test_secret_value";
  private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");

  private PaymentWebhookSignatureVerifier verifier(String secret) {
    TomatoProperties props =
        new TomatoProperties(
            new TomatoProperties.JwtProperties(
                "jwt-secret-key-at-least-32-bytes-long-abc",
                "tomato-live",
                "tomato-live-api",
                3600),
            new TomatoProperties.PaymentProperties(secret, 300),
            new TomatoProperties.EvalProperties(false),
            new TomatoProperties.DispatchProperties(5.0, 30, 60, 5, 1000, true),
            new TomatoProperties.TrackingProperties(new BigDecimal("24.0"), 60, 15000),
            new TomatoProperties.AiProperties("deterministic", ""));
    return new PaymentWebhookSignatureVerifier(props, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  void acceptsValidSignatureOverExactRawBody() {
    byte[] rawBody =
        "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"abc\",\"amount\":250.00}}"
            .getBytes(StandardCharsets.UTF_8);
    String header =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(
            SECRET, NOW.getEpochSecond(), rawBody);

    assertThatCode(() -> verifier(SECRET).verify(header, rawBody)).doesNotThrowAnyException();
  }

  @Test
  void rejectsModifiedWhitespaceInRawBody() {
    byte[] signedBody = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
    byte[] tamperedBody = "{ \"id\": \"evt_1\" }".getBytes(StandardCharsets.UTF_8);
    String header =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(
            SECRET, NOW.getEpochSecond(), signedBody);

    assertThatThrownBy(() -> verifier(SECRET).verify(header, tamperedBody))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void rejectsStaleTimestamp() {
    byte[] rawBody = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
    long oldTs = NOW.minusSeconds(301).getEpochSecond();
    String header = PaymentWebhookSignatureVerifier.computeSignatureHeader(SECRET, oldTs, rawBody);

    assertThatThrownBy(() -> verifier(SECRET).verify(header, rawBody))
        .isInstanceOf(DomainException.class)
        .extracting("code")
        .isEqualTo("STALE_SIGNATURE");
  }

  @Test
  void rejectsForgedSignature() {
    byte[] rawBody = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
    String header =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(
            "wrong_secret", NOW.getEpochSecond(), rawBody);

    assertThatThrownBy(() -> verifier(SECRET).verify(header, rawBody))
        .isInstanceOf(DomainException.class)
        .extracting("code")
        .isEqualTo("INVALID_SIGNATURE");
  }

  @Test
  void failsClosedWhenSecretNotConfigured() {
    byte[] rawBody = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
    assertThatThrownBy(() -> verifier("").verify("t=1,v1=aa", rawBody))
        .isInstanceOf(DomainException.class)
        .extracting("status")
        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
  }
}
