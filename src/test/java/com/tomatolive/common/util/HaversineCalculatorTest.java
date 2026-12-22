package com.tomatolive.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

class HaversineCalculatorTest {

  @Test
  void returnsZeroForSameCoordinates() {
    assertThat(HaversineCalculator.distanceKm(12.9716, 77.5946, 12.9716, 77.5946))
        .isCloseTo(0.0, Offset.offset(1e-9));
  }

  @Test
  void calculatesKnownBengaluruDistanceAccurately() {
    // MG Road (12.9756, 77.6066) to Koramangala (12.9352, 77.6245) ~ 4.9 km
    double dist = HaversineCalculator.distanceKm(12.9756, 77.6066, 12.9352, 77.6245);
    assertThat(dist).isCloseTo(4.9, Offset.offset(0.25));
  }

  @Test
  void rejectsOutOfRangeCoordinates() {
    assertThatThrownBy(() -> HaversineCalculator.validateCoordinates(91.0, 77.5))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> HaversineCalculator.validateCoordinates(12.9, -181.0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> HaversineCalculator.validateCoordinates(Double.NaN, 77.5))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
