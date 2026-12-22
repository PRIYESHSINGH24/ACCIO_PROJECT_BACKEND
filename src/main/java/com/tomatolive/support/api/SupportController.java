package com.tomatolive.support.api;

import com.tomatolive.auth.SecurityUtils;
import com.tomatolive.support.api.SupportDtos.SupportAskRequest;
import com.tomatolive.support.api.SupportDtos.SupportAskResponse;
import com.tomatolive.support.service.AiSupportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/support")
@Tag(name = "AI Support")
public class SupportController {

  private final AiSupportService supportService;

  public SupportController(AiSupportService supportService) {
    this.supportService = supportService;
  }

  @PostMapping("/ask")
  @Operation(
      summary = "Ask grounded AI support about an owned order",
      description =
          "Verifies ownership before executing allowlisted read-only tools. Never fabricates status or ETA.")
  public SupportAskResponse ask(@Valid @RequestBody SupportAskRequest request) {
    return supportService.ask(request, SecurityUtils.requireActor());
  }
}
