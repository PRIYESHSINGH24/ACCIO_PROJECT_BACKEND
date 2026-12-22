package com.tomatolive.payments.api;

import com.tomatolive.payments.api.PaymentWebhookDtos.PaymentWebhookResponse;
import com.tomatolive.payments.service.PaymentWebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments")
public class PaymentWebhookController {

  private final PaymentWebhookService webhookService;

  public PaymentWebhookController(PaymentWebhookService webhookService) {
    this.webhookService = webhookService;
  }

  @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Process signed payment webhook",
      description =
          "Verifies X-Signature: t=<unix_seconds>,v1=<hex HMAC-SHA256(secret, '<t>.<raw body>')>.")
  public PaymentWebhookResponse handleWebhook(
      @RequestHeader(value = "X-Signature", required = false) String signatureHeader,
      @RequestBody byte[] rawBody) {
    return webhookService.processWebhook(signatureHeader, rawBody);
  }
}
