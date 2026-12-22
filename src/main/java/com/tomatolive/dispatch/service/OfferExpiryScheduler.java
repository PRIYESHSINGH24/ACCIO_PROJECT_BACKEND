package com.tomatolive.dispatch.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "tomato.dispatch.worker-enabled",
    havingValue = "true",
    matchIfMissing = true)
public class OfferExpiryScheduler {

  private static final Logger log = LoggerFactory.getLogger(OfferExpiryScheduler.class);
  private static final int BATCH_SIZE = 100;

  private final DispatchEngineService dispatchEngineService;

  public OfferExpiryScheduler(DispatchEngineService dispatchEngineService) {
    this.dispatchEngineService = dispatchEngineService;
  }

  @Scheduled(fixedDelayString = "${tomato.dispatch.expiry-poll-ms:1000}")
  public void sweepExpiredOffers() {
    int expired = dispatchEngineService.expireOverdueOffers(BATCH_SIZE);
    if (expired > 0) {
      log.info("Swept {} expired pending rider offers", expired);
    }
  }
}
