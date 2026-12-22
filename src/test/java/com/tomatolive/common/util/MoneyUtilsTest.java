package com.tomatolive.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyUtilsTest {

  @Test
  void computesExactBigDecimalLineTotalsWithoutFloatingPointDrift() {
    assertThat(MoneyUtils.lineTotal(new BigDecimal("0.10"), 3))
        .isEqualByComparingTo(new BigDecimal("0.30"));
    assertThat(MoneyUtils.lineTotal(new BigDecimal("199.99"), 2))
        .isEqualByComparingTo(new BigDecimal("399.98"));
  }

  @Test
  void comparesAmountsIgnoringScale() {
    assertThat(MoneyUtils.equalsAmount(new BigDecimal("250"), new BigDecimal("250.00"))).isTrue();
    assertThat(MoneyUtils.equalsAmount(new BigDecimal("250.01"), new BigDecimal("250.00")))
        .isFalse();
  }

  @Test
  void rejectsInvalidQuantitiesAndNegativePrices() {
    assertThatThrownBy(() -> MoneyUtils.lineTotal(new BigDecimal("10.00"), 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MoneyUtils.lineTotal(new BigDecimal("-1.00"), 1))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
