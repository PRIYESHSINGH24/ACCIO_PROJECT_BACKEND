package com.tomatolive.orders.repository;

import com.tomatolive.orders.domain.IdempotencyRecord;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, UUID> {
  Optional<IdempotencyRecord> findByActorIdAndEndpointAndIdempotencyKey(
      UUID actorId, String endpoint, String idempotencyKey);
}
