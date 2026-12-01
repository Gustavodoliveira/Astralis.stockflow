package com.astralis.flow.stockflow_api.model.dtos.inventory;

import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import com.astralis.flow.stockflow_api.model.entities.InventoryCount;

public record InventoryCountResponse(UUID id,Long productId,String productName,String unit,String lot,
    Long warehouseId,String warehouseName,BigDecimal countedQuantity,BigDecimal systemQuantity,BigDecimal difference,
    Long externalLotId,boolean newLot,String location,String lotDescription,LocalDate fabricationDate,LocalDate expiryDate,
    String invoice,String observations,BigDecimal unitCost,UUID createdBy,String createdByName,Instant createdAt,
    UUID registeredBy,String registeredByName,Instant submittedAt,Instant registeredAt,InventoryCount.State state,
    String reconciledByName,Instant reconciledAt,String reconciliationEvidence) {
  public static InventoryCountResponse of(InventoryCount c) {
    return new InventoryCountResponse(c.getId(),c.getProductId(),c.getProductName(),c.getUnit(),c.getLot(),
        c.getWarehouseId(),c.getWarehouseName(),c.getCountedQuantity(),c.getSystemQuantity(),c.getDifference(),
        c.getExternalLotId(),c.isNewLot(),c.getLocation(),c.getLotDescription(),c.getFabricationDate(),c.getExpiryDate(),
        c.getInvoice(),c.getObservations(),c.getUnitCost(),c.getCreatedBy(),c.getCreatedByName(),c.getCreatedAt(),
        c.getRegisteredBy(),c.getRegisteredByName(),c.getSubmittedAt(),c.getRegisteredAt(),c.getState(),
        c.getReconciledByName(),c.getReconciledAt(),c.getReconciliationEvidence());
  }
}
