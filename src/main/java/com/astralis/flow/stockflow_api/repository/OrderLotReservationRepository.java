package com.astralis.flow.stockflow_api.repository;

import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import com.astralis.flow.stockflow_api.model.entities.OrderLotReservation;

public interface OrderLotReservationRepository extends JpaRepository<OrderLotReservation, UUID> {
  @Query("select r from OrderLotReservation r join fetch r.item i "
      + "where i.produto = :product and i.externalOrder.id <> :orderId and (i.externalOrder.statusInterno is null or i.externalOrder.statusInterno not in ('faturado','cancelado'))")
  List<OrderLotReservation> findOtherReservations(@Param("product") Long product, @Param("orderId") UUID orderId);
  interface ReservationTotal {
    Long getLotId(); Long getProductId(); String getLotCode(); Long getReserved();
  }

  @Query("select r.externalLotId as lotId, sum(r.quantity) as reserved from OrderLotReservation r "
      + "where r.externalLotId in :lotIds and (r.item.externalOrder.statusInterno is null "
      + "or r.item.externalOrder.statusInterno not in ('faturado','cancelado')) group by r.externalLotId")
  List<ReservationTotal> activeTotalsByLot(@Param("lotIds") Collection<Long> lotIds);

  @Query("select r.item.produto as productId, r.lote as lotCode, sum(r.quantity) as reserved from OrderLotReservation r "
      + "where r.externalLotId is null and r.item.produto in :productIds "
      + "and (r.item.externalOrder.statusInterno is null or r.item.externalOrder.statusInterno not in ('faturado','cancelado')) "
      + "group by r.item.produto, r.lote")
  List<ReservationTotal> activeLegacyTotals(@Param("productIds") Collection<Long> productIds);

}
