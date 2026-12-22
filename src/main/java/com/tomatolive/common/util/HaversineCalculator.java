package com.tomatolive.common.util;

public final class HaversineCalculator {

  private static final double EARTH_RADIUS_KM = 6371.0088;

  private HaversineCalculator() {}

  public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
    validateCoordinates(lat1, lng1);
    validateCoordinates(lat2, lng2);

    double dLat = Math.toRadians(lat2 - lat1);
    double dLng = Math.toRadians(lng2 - lng1);
    double radLat1 = Math.toRadians(lat1);
    double radLat2 = Math.toRadians(lat2);

    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(radLat1) * Math.cos(radLat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return EARTH_RADIUS_KM * c;
  }

  public static void validateCoordinates(double lat, double lng) {
    if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
      throw new IllegalArgumentException("Latitude must be between -90 and 90");
    }
    if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
      throw new IllegalArgumentException("Longitude must be between -180 and 180");
    }
  }
}
