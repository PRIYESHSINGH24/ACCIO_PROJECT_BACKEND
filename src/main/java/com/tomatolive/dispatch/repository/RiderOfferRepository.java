package com.tomatolive.dispatch.repository;

import com.tomatolive.dispatch.domain.OfferStatus;
import com.tomatolive.dispatch.domain.RiderOffer;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT o FROM RiderOffer o WHERE o.id = :id")
  Optional<RiderOffer> findByIdForUpdate(@Param("id") UUID id);

  Optional<RiderOffer> findByOrderIdAndStatus(UUID orderId, OfferStatus status);

  List<RiderOffer> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

  @Query(
      "SELECT o FROM RiderOffer o WHERE o.riderId = :riderId AND o.status = 'PENDING' "
          + "AND o.expiresAt > CURRENT_TIMESTAMP ORDER BY o.createdAt ASC")
  List<RiderOffer> findActivePendingOffersForRider(@Param("riderId") UUID riderId);

  @Query(
      value =
          "SELECT * FROM rider_offers WHERE status = 'PENDING' AND expires_at <= NOW() "
              + "ORDER BY expires_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED",
      nativeQuery = true)
  List<RiderOffer> findExpiredPendingOffersForUpdate(@Param("limit") int limit);

  @Query(value = "SELECT NOW()", nativeQuery = true)
  Instant currentDatabaseTime();

  @Query("SELECT o.riderId FROM RiderOffer o WHERE o.orderId = :orderId")
  List<UUID> findPreviouslyOfferedRiderIds(@Param("orderId") UUID orderId);
}
