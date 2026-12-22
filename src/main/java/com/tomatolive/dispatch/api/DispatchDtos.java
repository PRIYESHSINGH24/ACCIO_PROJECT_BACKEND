package com.tomatolive.dispatch.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public final class DispatchDtos {

  private DispatchDtos() {}

  public record RiderOffersResponse(List<RiderOfferItem> offers) {}

  /** Exact evaluator contract: {"offers": [{"offer_id": "...", "order_id": "..."}]} */
  public record RiderOfferItem(
      @JsonProperty("offer_id") String offerId, @JsonProperty("order_id") String orderId) {}

  public record AcceptOfferResponse(
      @JsonProperty("offer_id") String offerId,
      @JsonProperty("order_id") String orderId,
      @JsonProperty("rider_id") String riderId,
      String status) {}

  public record DispatchJobMessage(
      @JsonProperty("order_id") String orderId,
      @JsonProperty("restaurant_id") String restaurantId,
      int attempt,
      @JsonProperty("excluded_rider_ids") List<String> excludedRiderIds) {}
}
