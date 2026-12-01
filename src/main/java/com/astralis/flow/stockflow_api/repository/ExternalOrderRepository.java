package com.astralis.flow.stockflow_api.repository;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.astralis.flow.stockflow_api.model.entities.ExternalOrder;

@Repository
public interface ExternalOrderRepository extends JpaRepository<ExternalOrder, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<ExternalOrder> findByExternalId(Long externalId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT o FROM ExternalOrder o WHERE o.id = :id")
  Optional<ExternalOrder> findByIdForAssignment(@Param("id") UUID id);

  boolean existsByExternalId(Long externalId);

  @Query("SELECT DISTINCT o FROM ExternalOrder o LEFT JOIN FETCH o.itens "
      + "WHERE lower(o.status) = 'stock' "
      + "AND (:start IS NULL OR o.dataCriacao >= :start) "
      + "AND (:end IS NULL OR o.dataCriacao < :end) ORDER BY o.dataCriacao DESC, o.id")
  List<ExternalOrder> findStockOrders(@Param("start") String start, @Param("end") String end);

  @Query("SELECT o FROM ExternalOrder o LEFT JOIN FETCH o.itens WHERE o.id = :id")
  Optional<ExternalOrder> findByIdWithItens(@Param("id") UUID id);
  @Query("SELECT DISTINCT o FROM ExternalOrder o LEFT JOIN FETCH o.itens "
      + "WHERE lower(o.status) = 'stock' AND o.statusInterno IN ('separado_com_pendencias', 'separado') "
      + "ORDER BY o.updatedAt ASC, o.id")
  List<ExternalOrder> findSeparated();

}
