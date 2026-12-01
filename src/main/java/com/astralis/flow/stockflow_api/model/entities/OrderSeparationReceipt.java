package com.astralis.flow.stockflow_api.model.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity @Table(name="order_separation_receipt") @Getter @Setter @NoArgsConstructor
public class OrderSeparationReceipt {
  @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
  @Column(name="order_id",nullable=false) private UUID orderId;
  @Column(name="created_at",nullable=false) private Instant createdAt;
  @Column(name="pdf_content",nullable=false,columnDefinition="bytea") private byte[] pdfContent;
}
