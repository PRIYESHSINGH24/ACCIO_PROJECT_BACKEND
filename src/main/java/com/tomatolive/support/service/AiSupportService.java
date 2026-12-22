package com.tomatolive.support.service;

import com.tomatolive.auth.AuthenticatedActor;
import com.tomatolive.common.exception.DomainException;
import com.tomatolive.orders.domain.Order;
import com.tomatolive.orders.repository.OrderRepository;
import com.tomatolive.support.api.SupportDtos.SupportAskRequest;
import com.tomatolive.support.api.SupportDtos.SupportAskResponse;
import com.tomatolive.users.domain.RoleName;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AiSupportService {

  private static final Logger log = LoggerFactory.getLogger(AiSupportService.class);

  private final OrderRepository orderRepository;
  private final SupportToolRegistry toolRegistry;
  private final AiSupportAdapter aiAdapter;
  private final Clock clock;

  public AiSupportService(
      OrderRepository orderRepository,
      SupportToolRegistry toolRegistry,
      AiSupportAdapter aiAdapter,
      Clock clock) {
    this.orderRepository = orderRepository;
    this.toolRegistry = toolRegistry;
    this.aiAdapter = aiAdapter;
    this.clock = clock;
  }

  public SupportAskResponse ask(SupportAskRequest request, AuthenticatedActor actor) {
    // Verify ownership strictly from authoritative DB record and JWT before running ANY tool.
    Order order =
        orderRepository
            .findById(request.orderId())
            .orElseThrow(
                () ->
                    new DomainException(
                        HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

    if (actor.role() != RoleName.ADMIN
        && !(actor.role() == RoleName.CUSTOMER && order.getCustomerId().equals(actor.actorId()))) {
      throw new DomainException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "You are not authorized to ask support about this order");
    }

    List<String> toolsUsed = new ArrayList<>();
    Map<String, Object> facts = new LinkedHashMap<>();

    facts.put(
        "order_summary", toolRegistry.executeTool(SupportToolRegistry.TOOL_ORDER_SUMMARY, order));
    toolsUsed.add(SupportToolRegistry.TOOL_ORDER_SUMMARY);

    facts.put(
        "latest_status", toolRegistry.executeTool(SupportToolRegistry.TOOL_LATEST_STATUS, order));
    toolsUsed.add(SupportToolRegistry.TOOL_LATEST_STATUS);

    facts.put(
        "rider_location", toolRegistry.executeTool(SupportToolRegistry.TOOL_RIDER_LOCATION, order));
    toolsUsed.add(SupportToolRegistry.TOOL_RIDER_LOCATION);

    facts.put("eta", toolRegistry.executeTool(SupportToolRegistry.TOOL_ORDER_ETA, order));
    toolsUsed.add(SupportToolRegistry.TOOL_ORDER_ETA);

    facts.put("timeline", toolRegistry.executeTool(SupportToolRegistry.TOOL_ORDER_TIMELINE, order));
    toolsUsed.add(SupportToolRegistry.TOOL_ORDER_TIMELINE);

    String lowerQ = request.question().toLowerCase();
    if (lowerQ.contains("late") || lowerQ.contains("delay") || lowerQ.contains("why")) {
      facts.put("delay", toolRegistry.executeTool(SupportToolRegistry.TOOL_CLASSIFY_DELAY, order));
      toolsUsed.add(SupportToolRegistry.TOOL_CLASSIFY_DELAY);
    }

    String answer;
    String providerUsed = aiAdapter.providerName();
    try {
      answer = aiAdapter.composeAnswer(request.question(), facts);
    } catch (RuntimeException ex) {
      log.warn("AI adapter {} failed; returning transparent fallback", providerUsed, ex);
      providerUsed = "fallback";
      answer =
          "Order "
              + order.getId()
              + " is currently "
              + order.getStatus()
              + ". Live AI formatting is temporarily unavailable; please inspect structured_facts.";
    }

    return new SupportAskResponse(
        order.getId(), answer, providerUsed, true, toolsUsed, facts, Instant.now(clock));
  }
}
