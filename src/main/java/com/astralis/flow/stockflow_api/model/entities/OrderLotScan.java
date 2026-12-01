package com.astralis.flow.stockflow_api.model.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity @Table(name="order_lot_scan") @Getter @Setter @NoArgsConstructor
public class OrderLotScan {
  @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
  @Column(name="order_id",nullable=false) private UUID orderId;
  @Column(name="item_id",nullable=false) private UUID itemId;
  @Column(name="reservation_id",nullable=false) private UUID reservationId;
  @Column(name="expected_lot",nullable=false,length=100) private String expectedLot;
  @Column(name="scanned_lot",nullable=false,length=100) private String scannedLot;
  @Column(nullable=false) private Integer quantity;
  @Column(name="scanned_at",nullable=false) private Instant scannedAt;
  @Column(name="actor_id",nullable=false) private UUID actorId;
  @Column(name="actor_name",nullable=false,length=120) private String actorName;
  @Column(name="product_name",nullable=false,length=255) private String productName;
}
