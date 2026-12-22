package com.tomatolive.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class MoneyUtils {

  public static final int SCALE = 2;
  public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

  private MoneyUtils() {}

  public static BigDecimal normalize(BigDecimal amount) {
    if (amount == null) {
      throw new IllegalArgumentException("Amount must not be null");
    }
    return amount.setScale(SCALE, ROUNDING);
  }

  public static BigDecimal lineTotal(BigDecimal unitPrice, int quantity) {
    if (quantity <= 0) {
      throw new IllegalArgumentException("Quantity must be positive");
    }
    if (unitPrice == null || unitPrice.compareTo(BigDecimal.ZERO) < 0) {
      throw new IllegalArgumentException("Unit price must be non-negative");
    }
    return normalize(unitPrice.multiply(BigDecimal.valueOf(quantity)));
  }

  public static boolean equalsAmount(BigDecimal a, BigDecimal b) {
    if (a == null || b == null) {
      return false;
    }
    return a.compareTo(b) == 0;
  }

  public static String sha256Hex(String input) {
    return sha256Hex(input.getBytes(StandardCharsets.UTF_8));
  }

  public static String sha256Hex(byte[] input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(input));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", e);
    }
  }
}
