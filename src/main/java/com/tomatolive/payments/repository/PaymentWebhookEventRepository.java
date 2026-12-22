package com.tomatolive.payments.repository;

import com.tomatolive.payments.domain.PaymentWebhookEvent;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, UUID> {
  Optional<PaymentWebhookEvent> findByEventId(String eventId);
}
