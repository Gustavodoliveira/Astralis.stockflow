package com.astralis.flow.stockflow_api.model.entities;

import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.*;

@Entity @Table(name="inventory_count",uniqueConstraints=@UniqueConstraint(columnNames={"created_by","client_request_id"}))
@Getter @Setter @NoArgsConstructor
public class InventoryCount {
  public enum State { COUNTED, READY, SENDING, REGISTERED, REJECTED, UNCERTAIN }
  @Id private UUID id;
  @Column(nullable=false,length=100) private String clientRequestId;
  @Column(nullable=false,length=64) private String requestFingerprint;
  @Column(nullable=false) private Long productId;
  @Column(nullable=false,length=255) private String productName;
  @Column(length=20) private String unit;
  @Column(nullable=false,length=100) private String lot;
  @Column(nullable=false) private Long warehouseId;
  @Column(nullable=false,length=255) private String warehouseName;
  @Column(nullable=false,precision=19,scale=3) private BigDecimal countedQuantity;
  @Column(precision=19,scale=3) private BigDecimal systemQuantity;
  @Column(precision=19,scale=3) private BigDecimal difference;
  private Long externalLotId;
  @Column(nullable=false) private boolean newLot;
  @Column(length=255) private String location;
  @Column(length=255) private String lotDescription;
  private LocalDate fabricationDate;
  private LocalDate expiryDate;
  @Column(length=100) private String invoice;
  @Column(length=2000) private String observations;
  @Column(precision=19,scale=6) private BigDecimal unitCost;
  @Column(nullable=false) private UUID createdBy;
  @Column(nullable=false,length=150) private String createdByName;
  @Column(nullable=false) private Instant createdAt;
  private UUID registeredBy;
  @Column(length=150) private String registeredByName;
  private Instant submittedAt;
  private Instant registeredAt;
  @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private State state;
  @Column(columnDefinition="TEXT") private String payload;
  @Column(columnDefinition="TEXT") private String externalResponse;
  private UUID reconciledBy;
  @Column(length=150) private String reconciledByName;
  private Instant reconciledAt;
  @Column(length=1000) private String reconciliationEvidence;
}
