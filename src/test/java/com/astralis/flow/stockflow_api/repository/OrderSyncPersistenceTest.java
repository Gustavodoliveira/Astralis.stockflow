package com.astralis.flow.stockflow_api.repository;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import jakarta.persistence.EntityManager;
import com.astralis.flow.stockflow_api.config.JpaConfig;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.mappers.ExternalOrderMapper;
import com.astralis.flow.stockflow_api.service.OrderSyncWriter;

@DataJpaTest(properties={"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({OrderSyncWriter.class, ExternalOrderMapper.class, JpaConfig.class})
class OrderSyncPersistenceTest {
  @Autowired OrderReservationLockRepository locks;
  @org.junit.jupiter.api.BeforeEach void seedLock() {
    var lock = new OrderReservationLock(); lock.setId(1L); locks.saveAndFlush(lock);
  }
  @Autowired OrderSyncWriter writer;
  @Autowired ExternalOrderRepository orders;
  @Autowired EntityManager em;

  private ExternalOrderDTO dto(long id, int quantity, String date) {
    var item = new ExternalOrderDTO.Produto(id*10,20L,quantity,BigDecimal.ONE,null,null,null,null,"KG",null,null);
    return new ExternalOrderDTO(id,"P"+id,1L,"stock",null,null,
        new ExternalOrderDTO.Datas(null,date+" 12:00:00",null),
        new ExternalOrderDTO.Valores(BigDecimal.ZERO,BigDecimal.TEN),List.of(item));
  }

  @Test void repeatedSyncUpdatesManagedItemsWithoutDuplicatingOrLosingLocalState() {
    var first = dto(1,2,"2026-12-01");
    assertThat(writer.saveBatch(List.of(first),Map.of(1L,"Cliente")).created()).isEqualTo(1);
    em.flush(); em.clear();
    var saved = orders.findByExternalId(1L).orElseThrow();
    var id = saved.getId();
    var itemId = saved.getItens().get(0).getId();
    saved.setUserId(UUID.randomUUID());
    var picker = saved.getUserId();
    saved.setStatusInterno("separacao");
    saved.getItens().get(0).setLote("ATRIBUIDO");
    em.flush(); em.clear();
    assertThat(writer.saveBatch(List.of(dto(1,9,"2026-12-01")),Map.of()).updated()).isEqualTo(1);
    em.flush(); em.clear();
    var updated = orders.findByExternalId(1L).orElseThrow();
    assertThat(orders.count()).isEqualTo(1);
    assertThat(updated.getId()).isEqualTo(id);
    assertThat(updated.getUserId()).isEqualTo(picker);
    assertThat(updated.getStatusInterno()).isEqualTo("separacao");
    assertThat(updated.getItens()).hasSize(1);
    assertThat(updated.getItens().get(0).getId()).isEqualTo(itemId);
    assertThat(updated.getItens().get(0).getLote()).isEqualTo("ATRIBUIDO");
    assertThat(updated.getItens().get(0).getQtde()).isEqualTo(9);
  }

  @Test void savedOrderDateRangeIncludesEntireLastDay() {
    writer.saveBatch(List.of(dto(1,1,"2026-12-01"),dto(2,1,"2026-12-02"),dto(3,1,"2026-12-03")),Map.of());
    em.flush(); em.clear();
    assertThat(orders.findStockOrders("2026-12-01","2026-12-03"))
        .extracting(ExternalOrder::getExternalId).containsExactly(2L,1L);
  }
}
