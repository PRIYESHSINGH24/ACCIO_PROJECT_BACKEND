package com.tomatolive.locations.api;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.locations.api.LocationDtos.UpdateLocationRequest;
import com.tomatolive.locations.api.LocationDtos.UpdateLocationResponse;
import com.tomatolive.locations.service.RiderLocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Riders")
public class RiderLocationController {

  private final RiderLocationService locationService;

  public RiderLocationController(RiderLocationService locationService) {
    this.locationService = locationService;
  }

  @PostMapping("/{id}/location")
  @Operation(summary = "Ingest rider GPS location update (~every 5s)")
  public UpdateLocationResponse updateLocation(
      @PathVariable UUID id, @Valid @RequestBody UpdateLocationRequest request) {
    return locationService.updateLocation(id, request, SecurityUtils.requireActor());
  }
}
