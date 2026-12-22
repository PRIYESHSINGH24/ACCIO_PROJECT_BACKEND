package com.tomatolive.payments.service;

import com.tomatolive.common.exception.DomainException;
import com.tomatolive.infrastructure.config.TomatoProperties;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class PaymentWebhookSignatureVerifier {

  private static final String HMAC_ALGORITHM = "HmacSHA256";

  private final String webhookSecret;
  private final long toleranceSeconds;
  private final Clock clock;

  public PaymentWebhookSignatureVerifier(TomatoProperties properties, Clock clock) {
    this.webhookSecret = properties.payment().webhookSecret();
    this.toleranceSeconds = properties.payment().webhookToleranceSeconds();
    this.clock = clock;
  }

  public ParsedSignature verify(String signatureHeader, byte[] rawBody) {
    if (webhookSecret == null || webhookSecret.isBlank()) {
      throw new DomainException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "WEBHOOK_SECRET_NOT_CONFIGURED",
          "PAYMENT_WEBHOOK_SECRET is not configured");
    }
    if (signatureHeader == null || signatureHeader.isBlank()) {
      throw new DomainException(
          HttpStatus.UNAUTHORIZED, "MISSING_SIGNATURE", "Missing X-Signature header");
    }

    ParsedSignature parsed = parseHeader(signatureHeader);
    long nowEpoch = Instant.now(clock).getEpochSecond();
    long drift = Math.abs(nowEpoch - parsed.timestampSeconds());
    if (drift > toleranceSeconds) {
      throw new DomainException(
          HttpStatus.UNAUTHORIZED,
          "STALE_SIGNATURE",
          "Webhook signature timestamp is outside the allowed tolerance window");
    }

    byte[] expectedMac = computeHmac(webhookSecret, parsed.timestampSeconds(), rawBody);
    byte[] providedMac;
    try {
      providedMac = HexFormat.of().parseHex(parsed.v1Hex());
    } catch (IllegalArgumentException ex) {
      throw new DomainException(
          HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Invalid hex signature format");
    }

    // Constant-time comparison prevents timing side-channel attacks.
    if (!MessageDigest.isEqual(expectedMac, providedMac)) {
      throw new DomainException(
          HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Webhook signature verification failed");
    }

    return parsed;
  }

  public static String computeSignatureHeader(
      String secret, long timestampSeconds, byte[] rawBody) {
    byte[] mac = computeHmac(secret, timestampSeconds, rawBody);
    return "t=" + timestampSeconds + ",v1=" + HexFormat.of().formatHex(mac);
  }

  private static byte[] computeHmac(String secret, long timestampSeconds, byte[] rawBody) {
    try {
      Mac mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
      mac.update((timestampSeconds + ".").getBytes(StandardCharsets.UTF_8));
      mac.update(rawBody);
      return mac.doFinal();
    } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
      throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
    }
  }

  private ParsedSignature parseHeader(String header) {
    Long timestamp = null;
    String v1 = null;
    for (String part : header.split(",")) {
      String trimmed = part.trim();
      int eq = trimmed.indexOf('=');
      if (eq <= 0 || eq == trimmed.length() - 1) {
        continue;
      }
      String key = trimmed.substring(0, eq).trim();
      String value = trimmed.substring(eq + 1).trim();
      if ("t".equals(key)) {
        try {
          timestamp = Long.parseLong(value);
        } catch (NumberFormatException ex) {
          throw new DomainException(
              HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Invalid signature timestamp");
        }
      } else if ("v1".equals(key)) {
        v1 = value.toLowerCase();
      }
    }
    if (timestamp == null || v1 == null || v1.isBlank()) {
      throw new DomainException(
          HttpStatus.UNAUTHORIZED,
          "INVALID_SIGNATURE",
          "X-Signature must contain t=<unix_seconds>,v1=<hex>");
    }
    return new ParsedSignature(timestamp, v1);
  }

  public record ParsedSignature(long timestampSeconds, String v1Hex) {}
}
