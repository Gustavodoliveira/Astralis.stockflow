package com.astralis.flow.stockflow_api.repository;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
import com.astralis.flow.stockflow_api.model.entities.OrderSeparationReceipt;
public interface OrderSeparationReceiptRepository extends JpaRepository<OrderSeparationReceipt,UUID> {
  Optional<OrderSeparationReceipt> findFirstByOrderIdOrderByCreatedAtDescIdDesc(UUID orderId);
}
