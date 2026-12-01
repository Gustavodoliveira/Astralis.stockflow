package com.astralis.flow.stockflow_api.repository;

import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import com.astralis.flow.stockflow_api.model.entities.InventoryCount;

public interface InventoryCountRepository extends JpaRepository<InventoryCount,UUID> {
  Optional<InventoryCount> findByCreatedByAndClientRequestId(UUID userId,String key);
  Page<InventoryCount> findAllByOrderByCreatedAtDescIdDesc(Pageable page);
  boolean existsByProductIdAndWarehouseIdAndLotAndNewLotTrueAndStateInAndIdNot(
      Long productId,Long warehouseId,String lot,Collection<InventoryCount.State> states,UUID id);
}
