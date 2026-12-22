package com.tomatolive.infrastructure.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "tomato")
public record TomatoProperties(
    @NotNull JwtProperties jwt,
    @NotNull PaymentProperties payment,
    @NotNull EvalProperties eval,
    @NotNull DispatchProperties dispatch,
    @NotNull TrackingProperties tracking,
    @NotNull AiProperties ai) {

  public record JwtProperties(
      @NotBlank String secret,
      @NotBlank String issuer,
      @NotBlank String audience,
      @Min(60) long expirationSeconds) {}

  public record PaymentProperties(String webhookSecret, @Min(10) long webhookToleranceSeconds) {}

  public record EvalProperties(boolean enableActors) {}

  public record DispatchProperties(
      @DecimalMin("0.1") double radiusKm,
      @Min(1) int offerTtlSeconds,
      @Min(1) int riderOfflineSeconds,
      @Min(1) int maxRetryAttempts,
      @Min(100) long retryBaseDelayMs,
      boolean workerEnabled) {}

  public record TrackingProperties(
      @NotNull @DecimalMin("1.0") BigDecimal avgCitySpeedKmh,
      @Min(1) int locationStaleSeconds,
      @Min(1000) long sseHeartbeatMs) {}

  public record AiProperties(@NotBlank String provider, String apiKey) {}
}
