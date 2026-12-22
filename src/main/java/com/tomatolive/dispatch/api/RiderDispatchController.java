package com.tomatolive.dispatch.api;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.dispatch.api.DispatchDtos.AcceptOfferResponse;
import com.tomatolive.dispatch.api.DispatchDtos.RiderOffersResponse;
import com.tomatolive.dispatch.service.DispatchEngineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Riders")
public class RiderDispatchController {

  private final DispatchEngineService dispatchEngineService;

  public RiderDispatchController(DispatchEngineService dispatchEngineService) {
    this.dispatchEngineService = dispatchEngineService;
  }

  @GetMapping("/{id}/offers")
  @Operation(summary = "List active pending offers for the authenticated rider")
  public RiderOffersResponse getOffers(@PathVariable UUID id) {
    return dispatchEngineService.getPendingOffers(id, SecurityUtils.requireActor());
  }

  @PostMapping("/{id}/offers/{offerId}/accept")
  @Operation(summary = "Atomically accept a pending, non-expired rider offer")
  public AcceptOfferResponse acceptOffer(@PathVariable UUID id, @PathVariable UUID offerId) {
    return dispatchEngineService.acceptOffer(id, offerId, SecurityUtils.requireActor());
  }
}
