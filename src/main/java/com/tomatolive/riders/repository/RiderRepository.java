package com.tomatolive.riders.repository;

import com.tomatolive.riders.domain.Rider;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

  Optional<Rider> findByUserId(UUID userId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM Rider r WHERE r.id = :id")
  Optional<Rider> findByIdForUpdate(@Param("id") UUID id);
}
