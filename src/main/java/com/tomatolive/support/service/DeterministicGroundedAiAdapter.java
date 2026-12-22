package com.tomatolive.support.service;

import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Default grounded adapter that never fabricates order status, location, ETA, or delay reasons.
 * External AI providers fall back cleanly to this adapter on network/provider failures.
 */
@Component
public class DeterministicGroundedAiAdapter implements AiSupportAdapter {

  @Override
  public String providerName() {
    return "deterministic";
  }

  @Override
  @SuppressWarnings("unchecked")
  public String composeAnswer(String question, Map<String, Object> facts) {
    Map<String, Object> summary =
        (Map<String, Object>) facts.getOrDefault("order_summary", Map.of());
    Map<String, Object> eta = (Map<String, Object>) facts.getOrDefault("eta", Map.of());
    Map<String, Object> location =
        (Map<String, Object>) facts.getOrDefault("rider_location", Map.of());
    Map<String, Object> delay = (Map<String, Object>) facts.getOrDefault("delay", Map.of());

    String status = String.valueOf(summary.getOrDefault("status", "UNKNOWN"));
    String orderId = String.valueOf(summary.getOrDefault("id", "unknown"));

    StringBuilder sb = new StringBuilder();
    sb.append("Order ").append(orderId).append(" is currently ").append(status).append(".");

    if (Boolean.TRUE.equals(eta.get("available")) && eta.get("eta_minutes") != null) {
      sb.append(" Estimated delivery time is ")
          .append(eta.get("eta_minutes"))
          .append(" minutes (about ")
          .append(eta.get("distance_km"))
          .append(" km remaining).");
    } else {
      Object reason = eta.get("reason");
      sb.append(" Live ETA is currently unavailable");
      if (reason != null) {
        sb.append(" (").append(reason).append(")");
      }
      sb.append(".");
    }

    if (Boolean.TRUE.equals(location.get("available"))) {
      sb.append(" Latest verified rider location is available from ")
          .append(location.get("updated_at"))
          .append(".");
    } else if (Boolean.TRUE.equals(location.get("stale"))) {
      sb.append(" Rider location signal is currently stale.");
    }

    String lowerQ = question != null ? question.toLowerCase() : "";
    if ((lowerQ.contains("late") || lowerQ.contains("delay") || lowerQ.contains("why"))
        && !delay.isEmpty()) {
      sb.append(" Delay classification: ")
          .append(delay.getOrDefault("reason", "UNKNOWN"))
          .append(" (based on recorded system evidence).");
    }

    return sb.toString();
  }
}
