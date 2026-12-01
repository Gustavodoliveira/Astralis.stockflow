package com.astralis.flow.stockflow_api.model.entities;

import java.util.UUID;
import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;

@Entity
@Table(name = "order_lot_reservation")
@Getter @Setter @NoArgsConstructor
public class OrderLotReservation {
  @Id @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;
  @JsonIgnore @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "item_id", nullable = false)
  private ExternalOrderItem item;
  // Legacy assignments have no external lot ID until they are reassigned.
  @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="last_scan_id")
  private OrderLotScan lastScan;
  @Column(name = "external_lot_id") private Long externalLotId;
  @Column(nullable = false, length = 100) private String lote;
  @Column(nullable = false) private Integer quantity;
  @Column(name = "separated_quantity", nullable = false) private Integer separatedQuantity = 0;
  @Column(name = "data_validade", length = 30) private String dataValidade;
  @Column(length = 255) private String localizacao;
}
