package com.tomatolive.orders.api;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.orders.api.OrderDtos.CreateOrderRequest;
import com.tomatolive.orders.api.OrderDtos.OrderResponse;
import com.tomatolive.orders.api.OrderDtos.UpdateOrderStatusRequest;
import com.tomatolive.orders.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders")
public class OrderController {

  private final OrderService orderService;

  public OrderController(OrderService orderService) {
    this.orderService = orderService;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a new order (starts in PAYMENT_PENDING)")
  public OrderResponse createOrder(
      @Valid @RequestBody CreateOrderRequest request,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
    return orderService.createOrder(request, idempotencyKey, SecurityUtils.requireActor());
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get order details")
  public OrderResponse getOrder(@PathVariable UUID id) {
    return orderService.getOrder(id, SecurityUtils.requireActor());
  }

  @PostMapping("/{id}/status")
  @Operation(summary = "Transition order status according to the state machine")
  public OrderResponse updateStatus(
      @PathVariable UUID id, @Valid @RequestBody UpdateOrderStatusRequest request) {
    return orderService.updateStatus(
        id, request.status(), request.reason(), SecurityUtils.requireActor());
  }
}
