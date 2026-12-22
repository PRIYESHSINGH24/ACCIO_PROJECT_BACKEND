package com.tomatolive.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class TomatoPropertiesTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withUserConfiguration(TestConfig.class)
          .withPropertyValues(
              "tomato.jwt.secret=test-secret-key-minimum-32-bytes-long",
              "tomato.jwt.issuer=tomato-live",
              "tomato.jwt.audience=tomato-live-api",
              "tomato.jwt.expiration-seconds=3600",
              "tomato.payment.webhook-tolerance-seconds=300",
              "tomato.eval.enable-actors=false",
              "tomato.dispatch.radius-km=5.0",
              "tomato.dispatch.offer-ttl-seconds=30",
              "tomato.dispatch.rider-offline-seconds=60",
              "tomato.dispatch.max-retry-attempts=5",
              "tomato.dispatch.retry-base-delay-ms=1000",
              "tomato.dispatch.worker-enabled=true",
              "tomato.tracking.avg-city-speed-kmh=24.0",
              "tomato.tracking.location-stale-seconds=60",
              "tomato.tracking.sse-heartbeat-ms=15000",
              "tomato.ai.provider=deterministic");

  @Test
  void bindsExpectedDefaultsAndKeepsEvalDisabled() {
    contextRunner.run(
        context -> {
          TomatoProperties props = context.getBean(TomatoProperties.class);
          assertThat(props.eval().enableActors()).isFalse();
          assertThat(props.dispatch().offerTtlSeconds()).isEqualTo(30);
          assertThat(props.dispatch().riderOfflineSeconds()).isEqualTo(60);
          assertThat(props.dispatch().radiusKm()).isEqualTo(5.0);
          assertThat(props.tracking().avgCitySpeedKmh())
              .isEqualByComparingTo(new BigDecimal("24.0"));
          assertThat(props.ai().provider()).isEqualTo("deterministic");
        });
  }

  @Test
  void rejectsMissingJwtSecret() {
    new ApplicationContextRunner()
        .withUserConfiguration(TestConfig.class)
        .withPropertyValues(
            "tomato.jwt.issuer=tomato-live",
            "tomato.jwt.audience=tomato-live-api",
            "tomato.jwt.expiration-seconds=3600",
            "tomato.payment.webhook-tolerance-seconds=300",
            "tomato.eval.enable-actors=false",
            "tomato.dispatch.radius-km=5.0",
            "tomato.dispatch.offer-ttl-seconds=30",
            "tomato.dispatch.rider-offline-seconds=60",
            "tomato.dispatch.max-retry-attempts=5",
            "tomato.dispatch.retry-base-delay-ms=1000",
            "tomato.dispatch.worker-enabled=true",
            "tomato.tracking.avg-city-speed-kmh=24.0",
            "tomato.tracking.location-stale-seconds=60",
            "tomato.tracking.sse-heartbeat-ms=15000",
            "tomato.ai.provider=deterministic")
        .run(context -> assertThat(context).hasFailed());
  }

  @Configuration
  @EnableConfigurationProperties(TomatoProperties.class)
  static class TestConfig {}
}
