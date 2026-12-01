package com.astralis.flow.stockflow_api.model.dtos.external.orders;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record SaveOrderSeparationRequest(
    boolean submitForCheck,
    @NotEmpty List<@NotNull @Valid Item> items) {
  public record Item(@NotNull UUID itemId, @Size(max=500) String note,
      @NotNull List<@NotNull @Valid Reservation> reservations) {}
  public record Reservation(@NotNull UUID reservationId, @NotNull @Min(0) Integer separatedQuantity) {}
}
