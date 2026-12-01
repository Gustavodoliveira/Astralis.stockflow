package com.astralis.flow.stockflow_api.repository;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
import com.astralis.flow.stockflow_api.model.entities.OrderLotScan;
public interface OrderLotScanRepository extends JpaRepository<OrderLotScan,UUID> {
  List<OrderLotScan> findByOrderIdOrderByScannedAtAscIdAsc(UUID orderId);
}
