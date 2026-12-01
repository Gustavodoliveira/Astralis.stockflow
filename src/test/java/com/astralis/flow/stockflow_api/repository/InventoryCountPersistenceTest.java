package com.astralis.flow.stockflow_api.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.config.JpaConfig;
import com.astralis.flow.stockflow_api.model.dtos.inventory.*;
import com.astralis.flow.stockflow_api.model.dtos.external.products.ProductResponseDTO;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.*;
import com.astralis.flow.stockflow_api.service.*;
import static com.astralis.flow.stockflow_api.model.entities.InventoryCount.State.*;

@DataJpaTest(properties={"spring.flyway.enabled=false","spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({InventoryCountStore.class,ProductionStockGuard.class,JpaConfig.class,InventoryCountPersistenceTest.JsonConfig.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class InventoryCountPersistenceTest {
  @org.springframework.boot.test.context.TestConfiguration static class JsonConfig { @Bean ObjectMapper inventoryJson(){return new ObjectMapper();} }
  @Autowired InventoryCountStore store;
  @Autowired InventoryCountRepository counts;
  @Autowired UserRepository users;
  @Autowired OrderReservationLockRepository locks;
  @Autowired PlatformTransactionManager manager;
  @MockitoBean StockIntegrationService catalog;
  @MockitoBean StockQueryService stock;
  @MockitoBean InventoryLotGateway lots;
  User picker,admin;
  SaveInventoryCountRequest request(String key) {
    return new SaveInventoryCountRequest(key,2L,"L1",3L,new BigDecimal("11.375"),"A-02","Erva contada",
      LocalDate.of(2026,1,1),LocalDate.of(2028,1,1),null,"Conferido",new BigDecimal("4.50"));
  }
  @BeforeEach void setup() {
    new TransactionTemplate(manager).executeWithoutResult(t->{
      counts.deleteAllInBatch();users.deleteAllInBatch();var lock=new OrderReservationLock();lock.setId(1L);locks.saveAndFlush(lock);
      picker=user("picker@test.com","Separador",Role.PICKER);admin=user("admin@test.com","Responsável",Role.ADMIN);
    });
    when(catalog.getProductsById("2")).thenReturn(List.of(new ProductResponseDTO(2L,"ERVA1","Erva oficial","KG",null,null,null,null,null,"ativo",null)));
    when(stock.warehouses()).thenReturn(List.of(new StockQueryService.Warehouse(3L,"D3","Galpão 3","ativo")));
    when(lots.find(2L,"L1",3L)).thenReturn(Optional.empty());
  }
  User user(String email,String name,Role role) {var u=new User();u.setEmail(email);u.setName(name);u.setRole(role);u.setEnabled(true);u.setPassword("test");return users.saveAndFlush(u);}
  String key(){return UUID.randomUUID().toString();}
  @Test void resolvesProductNameAndStoresServerAuthorshipAndDecimalDifference() {
    when(lots.find(2L,"L1",3L)).thenReturn(Optional.of(new InventoryLotGateway.Lot(90L,2L,3L,"L1",new BigDecimal("10.125"),"A",null,null)));
    var before=Instant.now();var c=store.save(request(key()),picker.getEmail());
    assertThat(c.getProductName()).isEqualTo("Erva oficial");assertThat(c.getProductId()).isEqualTo(2L);
    assertThat(c.getCreatedBy()).isEqualTo(picker.getId());assertThat(c.getCreatedByName()).isEqualTo("Separador");assertThat(c.getCreatedAt()).isBetween(before,Instant.now());
    assertThat(c.getSystemQuantity()).isEqualByComparingTo("10.125");assertThat(c.getDifference()).isEqualByComparingTo("1.250");
    assertThat(c.getState()).isEqualTo(COUNTED);assertThat(c.getExternalLotId()).isEqualTo(90L);
    assertThatThrownBy(()->store.prepare(c.getId(),admin.getEmail())).hasMessageContaining("já existe");
  }
  @Test void repeatedSaveAndSimultaneousSavesCreateOneRecord() throws Exception {
    var r=request(key());var executor=Executors.newFixedThreadPool(2);
    try {
      var one=executor.submit(()->store.save(r,picker.getEmail()).getId());var two=executor.submit(()->store.save(r,picker.getEmail()).getId());
      assertThat(one.get(15,TimeUnit.SECONDS)).isEqualTo(two.get(15,TimeUnit.SECONDS));assertThat(counts.count()).isEqualTo(1);
    } finally {executor.shutdownNow();}
  }
  @Test void keyCannotBeReusedWithChangedData() {
    var r=request(key());store.save(r,picker.getEmail());
    var changed=new SaveInventoryCountRequest(r.clientRequestId(),2L,"L2",3L,BigDecimal.ONE,null,null,null,null,null,null,BigDecimal.ONE);
    assertThatThrownBy(()->store.save(changed,picker.getEmail())).hasMessageContaining("outros dados");assertThat(counts.count()).isEqualTo(1);
  }
  @Test void payloadIncludesAllFieldsAndBothResponsiblePeople() throws Exception {
    var c=store.save(request(key()),picker.getEmail());var submission=store.prepare(c.getId(),admin.getEmail());var body=new ObjectMapper().readTree(submission.payload());
    assertThat(body.path("produto").asLong()).isEqualTo(2L);assertThat(body.path("deposito").asLong()).isEqualTo(3L);
    assertThat(body.path("localizacao").asText()).isEqualTo("A-02");assertThat(body.path("qtde").decimalValue()).isEqualByComparingTo("11.375");
    assertThat(body.path("data_fabricacao").asText()).isEqualTo("2026-01-01 00:00:00");assertThat(body.has("nf")).isTrue();assertThat(body.path("nf").isNull()).isTrue();
    assertThat(body.path("obs").asText()).contains("Separador",picker.getId().toString(),"Responsável",admin.getId().toString(),c.getId().toString(),"Conferido");
    assertThat(store.get(c.getId()).getSubmittedAt()).isNotNull();assertThat(store.get(c.getId()).getState()).isEqualTo(SENDING);
    assertThatThrownBy(()->store.prepare(c.getId(),admin.getEmail())).hasMessageContaining("sem confirmação");
    var saved=store.result(c.getId(),REGISTERED,99L,"ok");assertThat(saved.getRegisteredAt()).isNotNull();assertThat(saved.getRegisteredBy()).isEqualTo(admin.getId());
    assertThat(store.prepare(c.getId(),admin.getEmail()).alreadyRegistered()).isTrue();
  }
  @Test void pickerCanCountButCannotRegister() {
    var c=store.save(request(key()),picker.getEmail());assertThatThrownBy(()->store.prepare(c.getId(),picker.getEmail())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  }
  @Test void anotherCountCannotDuplicatePendingRegistration() {
    var first=store.save(request(key()),picker.getEmail());var second=store.save(request(key()),picker.getEmail());store.prepare(first.getId(),admin.getEmail());
    assertThatThrownBy(()->store.prepare(second.getId(),admin.getEmail())).hasMessageContaining("processamento");
  }
  @Test void lotCreatedAfterCountBlocksNewRegistration() {
    var c=store.save(request(key()),picker.getEmail());when(lots.find(2L,"L1",3L)).thenReturn(Optional.of(new InventoryLotGateway.Lot(90L,2L,3L,"L1",BigDecimal.ONE,null,null,null)));
    assertThatThrownBy(()->store.prepare(c.getId(),admin.getEmail())).hasMessageContaining("já existe");assertThat(store.get(c.getId()).getState()).isEqualTo(READY);
  }
  @Test void uncertainReconciliationChecksIdentityAndKeepsEvidence() {
    var c=store.save(request(key()),picker.getEmail());store.prepare(c.getId(),admin.getEmail());store.result(c.getId(),UNCERTAIN,null,"timeout");
    when(lots.get(99L)).thenReturn(new InventoryLotGateway.Lot(99L,8L,3L,"L1",BigDecimal.ONE,null,null,null));
    assertThatThrownBy(()->store.reconcile(c.getId(),true,99L,"Lote encontrado",admin.getEmail())).hasMessageContaining("não corresponde");
    when(lots.get(99L)).thenReturn(new InventoryLotGateway.Lot(99L,2L,3L,"L1",BigDecimal.ONE,null,null,null));
    var saved=store.reconcile(c.getId(),true,99L,"Lote encontrado",admin.getEmail());assertThat(saved.getState()).isEqualTo(REGISTERED);
    assertThat(saved.getReconciledBy()).isEqualTo(admin.getId());assertThat(saved.getReconciliationEvidence()).isEqualTo("Lote encontrado");assertThat(saved.getExternalResponse()).isEqualTo("timeout");
  }
  @Test void activeSendCannotBePrematurelyReconciledAndNonAdminCannotReconcile() {
    var c=store.save(request(key()),picker.getEmail());store.prepare(c.getId(),admin.getEmail());
    assertThatThrownBy(()->store.reconcile(c.getId(),false,null,"Nada encontrado",admin.getEmail())).hasMessageContaining("5 minutos");
    store.result(c.getId(),UNCERTAIN,null,null);
    assertThatThrownBy(()->store.reconcile(c.getId(),false,null,"Nada encontrado",picker.getEmail())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(store.reconcile(c.getId(),false,null,"Nada encontrado",admin.getEmail()).getState()).isEqualTo(READY);
  }
  @Test void migrationCreatesAuditColumns() throws Exception {
    try(var connection=java.sql.DriverManager.getConnection("jdbc:h2:mem:inventory_migration;MODE=PostgreSQL")) {
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,new org.springframework.core.io.ClassPathResource("db/migration/V14__inventory_counts_and_lot_authorship.sql"));
      try(var result=connection.createStatement().executeQuery("select created_by,created_by_name,created_at,registered_by,submitted_at,registered_at from inventory_count")) {assertThat(result.getMetaData().getColumnCount()).isEqualTo(6);}
    }
  }
}
