package com.tomatolive.dispatch.repository;

import com.tomatolive.dispatch.domain.ReservationStatus;
import com.tomatolive.dispatch.domain.RiderCapacityReservation;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RiderCapacityReservationRepository
    extends JpaRepository<RiderCapacityReservation, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM RiderCapacityReservation r WHERE r.offerId = :offerId")
  Optional<RiderCapacityReservation> findByOfferIdForUpdate(@Param("offerId") UUID offerId);

  long countByRiderIdAndStatus(UUID riderId, ReservationStatus status);
}
