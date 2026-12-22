package com.tomatolive.dispatch.repository;

import com.tomatolive.dispatch.domain.AssignmentStatus;
import com.tomatolive.dispatch.domain.OrderAssignment;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderAssignmentRepository extends JpaRepository<OrderAssignment, UUID> {

  Optional<OrderAssignment> findByOrderIdAndStatus(UUID orderId, AssignmentStatus status);

  long countByRiderIdAndStatus(UUID riderId, AssignmentStatus status);

  boolean existsByOrderIdAndStatus(UUID orderId, AssignmentStatus status);
}
