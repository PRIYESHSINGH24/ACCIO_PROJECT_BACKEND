package com.tomatolive.support.repository;

import com.tomatolive.support.domain.DelayClassification;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DelayClassificationRepository extends JpaRepository<DelayClassification, UUID> {
  Optional<DelayClassification> findTopByOrderIdOrderByClassifiedAtDesc(UUID orderId);
}
