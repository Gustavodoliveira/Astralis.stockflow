package com.astralis.flow.stockflow_api.model.entities;

import java.time.*;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.*;

/** One immutable completion per business document, retained if the source is subsequently removed. */
@Entity @Table(name="operational_completion",uniqueConstraints=@UniqueConstraint(columnNames={"event_type","subject_id"}))
@Getter @Setter @NoArgsConstructor
public class OperationalCompletion {
  public enum Type { PRODUCTION, ORDER }
  @Id private UUID id;
  @Enumerated(EnumType.STRING) @Column(name="event_type",nullable=false,length=20) private Type eventType;
  @Column(name="subject_id",nullable=false) private UUID subjectId;
  @Column(name="completed_at") private Instant completedAt;
  @Column(name="completed_day",nullable=false) private LocalDate completedDay;
  @Column(name="picker_id") private UUID pickerId;
  @Column(name="picker_name",length=150) private String pickerName;
  @Column(name="with_shortage") private Boolean withShortage;
  @Column(nullable=false,length=30) private String source;
}
