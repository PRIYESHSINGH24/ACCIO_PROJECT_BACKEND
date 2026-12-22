package com.tomatolive.support.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SupportDtos {

  private SupportDtos() {}

  public record SupportAskRequest(
      @JsonProperty("order_id") @NotNull UUID orderId,
      @NotBlank @Size(max = 1000) String question) {}

  public record SupportAskResponse(
      @JsonProperty("order_id") UUID orderId,
      String answer,
      @JsonProperty("provider") String provider,
      @JsonProperty("grounded") boolean grounded,
      @JsonProperty("tools_used") List<String> toolsUsed,
      @JsonProperty("structured_facts") Map<String, Object> structuredFacts,
      @JsonProperty("answered_at") Instant answeredAt) {}
}
