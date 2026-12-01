package com.astralis.flow.stockflow_api.repository;

import org.springframework.data.jpa.repository.*;
import com.astralis.flow.stockflow_api.model.entities.OrderReservationLock;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface OrderReservationLockRepository extends JpaRepository<OrderReservationLock, Long> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from OrderReservationLock l where l.id = 1")
  Optional<OrderReservationLock> lockReservations();
}
