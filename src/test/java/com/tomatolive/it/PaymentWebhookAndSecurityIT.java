package com.tomatolive.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.payments.service.PaymentWebhookSignatureVerifier;
import com.tomatolive.restaurants.repository.MenuItemRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class PaymentWebhookAndSecurityIT extends AbstractIntegrationIT {

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private MenuItemRepository menuItemRepository;

  @Test
  void enforcesExactContractsWebhookSecurityAndCrossCustomerIsolation() throws Exception {
    // 1. Create persisted evaluation actors with real JWTs.
    String evalReq =
        """
        {"riders": 1, "restaurants": 1, "customers": 2, "near": {"lat": 12.9716, "lng": 77.5946}, "rider_capacity": 2}
        """;
    MvcResult evalResult =
        mockMvc
            .perform(
                post("/api/eval/actors").contentType(MediaType.APPLICATION_JSON).content(evalReq))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.riders[0].capacity").value(2))
            .andReturn();

    JsonNode actors = objectMapper.readTree(evalResult.getResponse().getContentAsString());
    String restaurantId = actors.get("restaurants").get(0).get("id").asText();
    String restaurantToken = actors.get("restaurants").get(0).get("token").asText();
    String customer1Token = actors.get("customers").get(0).get("token").asText();
    String customer2Token = actors.get("customers").get(1).get("token").asText();
    String riderId = actors.get("riders").get(0).get("id").asText();
    String riderToken = actors.get("riders").get(0).get("token").asText();

    UUID menuItemId =
        menuItemRepository
            .findByRestaurantIdAndAvailableTrue(UUID.fromString(restaurantId))
            .get(0)
            .getId();

    // 2. Create order idempotently (starts as PAYMENT_PENDING, server-calculated total 250.00).
    String orderReq =
        """
        {"restaurant_id":"%s","items":[{"menu_item_id":"%s","quantity":1}],"delivery_lat":12.98,"delivery_lng":77.60,"delivery_address":"Indiranagar"}
        """
            .formatted(restaurantId, menuItemId);

    MvcResult orderResult =
        mockMvc
            .perform(
                post("/api/orders")
                    .header("Authorization", "Bearer " + customer1Token)
                    .header("Idempotency-Key", "idem-it-1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(orderReq))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNotEmpty())
            .andExpect(jsonPath("$.status").value("PAYMENT_PENDING"))
            .andExpect(jsonPath("$.total").value(250.0))
            .andReturn();

    String orderId =
        objectMapper.readTree(orderResult.getResponse().getContentAsString()).get("id").asText();

    // Repeat with same idempotency key returns identical order ID.
    mockMvc
        .perform(
            post("/api/orders")
                .header("Authorization", "Bearer " + customer1Token)
                .header("Idempotency-Key", "idem-it-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderReq))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(orderId));

    // 3. Restaurant cannot accept before payment succeeds.
    mockMvc
        .perform(
            post("/api/orders/" + orderId + "/status")
                .header("Authorization", "Bearer " + restaurantToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"ACCEPTED\"}"))
        .andExpect(status().isConflict());

    // 4. Forged webhook rejected with 401.
    String validPayload =
        """
        {"id":"evt_it_1","type":"payment.succeeded","data":{"order_id":"%s","amount":250.00}}
        """
            .formatted(orderId)
            .trim();
    byte[] rawBody = validPayload.getBytes(StandardCharsets.UTF_8);
    long nowTs = Instant.now().getEpochSecond();

    mockMvc
        .perform(
            post("/api/payments/webhook")
                .header("X-Signature", "t=" + nowTs + ",v1=deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody))
        .andExpect(status().isUnauthorized());

    // 5. Stale webhook rejected with 401.
    String staleSig =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(
            TEST_WEBHOOK_SECRET, nowTs - 600, rawBody);
    mockMvc
        .perform(
            post("/api/payments/webhook")
                .header("X-Signature", staleSig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody))
        .andExpect(status().isUnauthorized());

    // 6. Wrong amount rejected with 400.
    byte[] wrongAmountBody =
        """
        {"id":"evt_it_bad_amt","type":"payment.succeeded","data":{"order_id":"%s","amount":1.00}}
        """
            .formatted(orderId)
            .trim()
            .getBytes(StandardCharsets.UTF_8);
    String wrongAmountSig =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(
            TEST_WEBHOOK_SECRET, nowTs, wrongAmountBody);
    mockMvc
        .perform(
            post("/api/payments/webhook")
                .header("X-Signature", wrongAmountSig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(wrongAmountBody))
        .andExpect(status().isBadRequest());

    // 7. Valid signed webhook moves order PAYMENT_PENDING -> PLACED.
    String validSig =
        PaymentWebhookSignatureVerifier.computeSignatureHeader(TEST_WEBHOOK_SECRET, nowTs, rawBody);
    mockMvc
        .perform(
            post("/api/payments/webhook")
                .header("X-Signature", validSig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("processed"))
        .andExpect(jsonPath("$.order_status").value("PLACED"));

    // 8. Duplicate identical webhook is idempotent (200).
    mockMvc
        .perform(
            post("/api/payments/webhook")
                .header("X-Signature", validSig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("duplicate"));

    // 9. Cross-customer order, tracking, and AI support access denied (403).
    mockMvc
        .perform(get("/api/orders/" + orderId).header("Authorization", "Bearer " + customer2Token))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get("/api/orders/" + orderId + "/track")
                .header("Authorization", "Bearer " + customer2Token))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            post("/api/support/ask")
                .header("Authorization", "Bearer " + customer2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"order_id\":\"" + orderId + "\",\"question\":\"Where is my order?\"}"))
        .andExpect(status().isForbidden());

    // 10. Rider offers contract returns {"offers": [...]}.
    MvcResult offersResult =
        mockMvc
            .perform(
                get("/api/riders/" + riderId + "/offers")
                    .header("Authorization", "Bearer " + riderToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.offers").isArray())
            .andReturn();
    assertThat(offersResult.getResponse().getContentAsString()).contains("\"offers\"");
  }
}
