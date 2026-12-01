package com.astralis.flow.stockflow_api.model.dtos.order_production_items;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.astralis.flow.stockflow_api.model.enums.ItemType;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateOrderProductionItemRequest(

    @NotNull(message = "ID da ordem é obrigatório") UUID orderId,

    @NotNull(message = "Tipo do item é obrigatório") ItemType itemType,

    @NotBlank(message = "ID externo do produto é obrigatório") @Size(max = 80, message = "ID externo deve ter no máximo 80 caracteres") String externalProductId,

    @NotBlank(message = "Nome do produto é obrigatório") @Size(max = 120, message = "Nome deve ter no máximo 120 caracteres") String productName,

    @NotBlank(message = "Unidade é obrigatória") @Size(max = 20, message = "Unidade deve ter no máximo 20 caracteres") String unit,

    @NotNull(message = "Quantidade é obrigatória") @DecimalMin(value = "0.001", message = "Quantidade deve ser maior que zero") BigDecimal quantity,

    @NotNull(message = "Peso unitário é obrigatório") @DecimalMin(value = "0.001", message = "Peso unitário deve ser maior que zero") BigDecimal unitWeight,

    @NotBlank(message = "Lote é obrigatório") @Size(max = 100, message = "Lote deve ter no máximo 100 caracteres") String lot,

    Integer externalLotId,

    @NotNull(message = "Data de fabricação é obrigatória") LocalDate dateFabrication,

    @NotNull(message = "Data de validade é obrigatória") LocalDate dateValidity,
    @jakarta.validation.constraints.Positive Long warehouseId,
    @Size(max=255) String location,
    @Size(max=255) String lotDescription,
    @Size(max=100) String invoice,
    @Size(max=2000) String observations,
    @DecimalMin("0") BigDecimal unitCost) {
  public CreateOrderProductionItemRequest(UUID orderId, ItemType itemType, String externalProductId, String productName, String unit, BigDecimal quantity, BigDecimal unitWeight, String lot, Integer externalLotId, LocalDate dateFabrication, LocalDate dateValidity) {
    this(orderId,itemType,externalProductId,productName,unit,quantity,unitWeight,lot,externalLotId,dateFabrication,dateValidity,null,null,null,null,null,null);
  }
}
