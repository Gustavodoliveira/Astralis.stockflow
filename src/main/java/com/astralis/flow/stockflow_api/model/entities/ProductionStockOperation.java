package com.astralis.flow.stockflow_api.model.entities;

import java.util.UUID;
import java.math.BigDecimal;
import java.time.Instant;
import jakarta.persistence.*;

/** Schema mapping; durable transitions are explicit conditional JDBC updates. */
@Entity @Table(name="production_stock_operation")
public class ProductionStockOperation {
  @Id @Column(name="item_id") private UUID itemId;
  @Column(name="order_id",nullable=false) private UUID orderId;
  @Column(name="item_type",nullable=false,length=10) private String itemType;
  @Column(name="lot_id") private Long lotId;
  @Column(nullable=false,precision=19,scale=3) private BigDecimal quantity;
  @Column(nullable=false,length=200) private String endpoint;
  @Column(nullable=false,columnDefinition="TEXT") private String payload;
  @Column(nullable=false,length=20) private String state;
  @Column(columnDefinition="TEXT") private String response;
  @Column(name="updated_at",nullable=false) private Instant updatedAt;
}
