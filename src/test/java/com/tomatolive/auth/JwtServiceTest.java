package com.tomatolive.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.users.domain.RoleName;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
  private static final String SECRET = "super-secret-jwt-key-that-is-at-least-32-bytes-long";

  private TomatoProperties props(String secret, long expSeconds) {
    return new TomatoProperties(
        new TomatoProperties.JwtProperties(secret, "tomato-live", "tomato-live-api", expSeconds),
        new TomatoProperties.PaymentProperties("whsec_test", 300),
        new TomatoProperties.EvalProperties(false),
        new TomatoProperties.DispatchProperties(5.0, 30, 60, 5, 1000, true),
        new TomatoProperties.TrackingProperties(new BigDecimal("24.0"), 60, 15000),
        new TomatoProperties.AiProperties("deterministic", ""));
  }

  @Test
  void generatesAndValidatesTokenWithActorClaims() {
    JwtService jwtService = new JwtService(props(SECRET, 3600), Clock.fixed(NOW, ZoneOffset.UTC));
    UUID userId = UUID.randomUUID();
    UUID actorId = UUID.randomUUID();

    String token = jwtService.generateToken(userId, actorId, RoleName.RIDER);
    Optional<AuthenticatedActor> parsed = jwtService.parseAndValidate(token);

    assertThat(parsed).isPresent();
    assertThat(parsed.get().userId()).isEqualTo(userId);
    assertThat(parsed.get().actorId()).isEqualTo(actorId);
    assertThat(parsed.get().role()).isEqualTo(RoleName.RIDER);
  }

  @Test
  void rejectsExpiredToken() {
    JwtService issuer = new JwtService(props(SECRET, 60), Clock.fixed(NOW, ZoneOffset.UTC));
    JwtService validator =
        new JwtService(props(SECRET, 60), Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC));

    String token = issuer.generateToken(UUID.randomUUID(), UUID.randomUUID(), RoleName.CUSTOMER);

    assertThat(validator.parseAndValidate(token)).isEmpty();
  }

  @Test
  void rejectsTokenSignedWithDifferentSecret() {
    JwtService issuer = new JwtService(props(SECRET, 3600), Clock.fixed(NOW, ZoneOffset.UTC));
    JwtService other =
        new JwtService(
            props("different-secret-key-at-least-32-bytes-long-abc", 3600),
            Clock.fixed(NOW, ZoneOffset.UTC));

    String token = issuer.generateToken(UUID.randomUUID(), UUID.randomUUID(), RoleName.RESTAURANT);

    assertThat(other.parseAndValidate(token)).isEmpty();
  }

  @Test
  void rejectsShortSecretAtStartup() {
    assertThatThrownBy(() -> new JwtService(props("short", 3600), Clock.fixed(NOW, ZoneOffset.UTC)))
        .isInstanceOf(IllegalStateException.class);
  }
}
