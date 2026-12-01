package com.astralis.flow.stockflow_api.model.dtos.external.orders;
import java.util.UUID;
import jakarta.validation.constraints.*;
public record ScanOrderLotRequest(@NotNull UUID reservationId,
    @NotBlank @Size(max=100) String lot, @NotNull @Min(1) Integer quantity) {}
