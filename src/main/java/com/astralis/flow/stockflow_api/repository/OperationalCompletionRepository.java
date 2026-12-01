package com.astralis.flow.stockflow_api.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.astralis.flow.stockflow_api.model.entities.OperationalCompletion;

public interface OperationalCompletionRepository extends JpaRepository<OperationalCompletion,UUID> {
  boolean existsByEventTypeAndSubjectId(OperationalCompletion.Type type,UUID subjectId);
}
