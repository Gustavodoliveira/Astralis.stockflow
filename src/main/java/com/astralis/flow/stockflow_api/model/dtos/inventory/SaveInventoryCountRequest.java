package com.astralis.flow.stockflow_api.model.dtos.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import jakarta.validation.constraints.*;

public record SaveInventoryCountRequest(
    @NotBlank @Size(min=20,max=100) String clientRequestId,
    @NotNull @Positive Long productId,
    @NotBlank @Size(max=100) @Pattern(regexp="[^;|]+",message="Código do lote inválido") String lot,
    @NotNull @Positive Long warehouseId,
    @NotNull @DecimalMin("0") @Digits(integer=16,fraction=3) BigDecimal countedQuantity,
    @Size(max=255) String location,
    @Size(max=255) String lotDescription,
    LocalDate fabricationDate,
    LocalDate expiryDate,
    @Size(max=100) String invoice,
    @Size(max=2000) String observations,
    @DecimalMin("0") @Digits(integer=13,fraction=6) BigDecimal unitCost) {}
