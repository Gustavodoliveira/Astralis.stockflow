package com.astralis.flow.stockflow_api.model.entities;

import jakarta.persistence.*;
import lombok.*;

@Entity @Table(name = "order_reservation_lock")
@Getter @Setter @NoArgsConstructor
public class OrderReservationLock {
  @Id private Long id;
}
