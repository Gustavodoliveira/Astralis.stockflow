package com.astralis.flow.stockflow_api.model.dtos.order_production_items;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.astralis.flow.stockflow_api.model.enums.ItemType;

public record OrderProductionItemResponse(
    UUID id,
    UUID orderId,
    ItemType itemType,
    String externalProductId,
    String productName,
    String unit,
    BigDecimal quantity,
    BigDecimal unitWeight,
    String lot,
    Integer externalLotId,
    LocalDate dateFabrication,
    LocalDate dateValidity,
    Long warehouseId,
    String location,
    String lotDescription,
    String invoice,
    String observations,
    BigDecimal unitCost) {
  public OrderProductionItemResponse(UUID id, UUID orderId, ItemType itemType, String externalProductId, String productName, String unit, BigDecimal quantity, BigDecimal unitWeight, String lot, Integer externalLotId, LocalDate dateFabrication, LocalDate dateValidity) {
    this(id,orderId,itemType,externalProductId,productName,unit,quantity,unitWeight,lot,externalLotId,dateFabrication,dateValidity,null,null,null,null,null,null);
  }
}
