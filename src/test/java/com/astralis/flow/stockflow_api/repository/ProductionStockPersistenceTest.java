package com.astralis.flow.stockflow_api.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.config.JpaConfig;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.*;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto;
import com.astralis.flow.stockflow_api.service.*;

@DataJpaTest(properties={"spring.flyway.enabled=false","spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({OperationalCompletionRecorder.class,ProductionStockStore.class,ProductionStockGuard.class,JpaConfig.class,ProductionStockPersistenceTest.JsonConfig.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class ProductionStockPersistenceTest {
  @org.springframework.boot.test.context.TestConfiguration static class JsonConfig { @Bean ObjectMapper productionJson(){return new ObjectMapper();} }
  @Autowired OperationalCompletionRepository completionEvents;
  @Autowired ProductionStockStore store;
  @Autowired ProductionStockGuard guard;
  @Autowired OrderProductionRepository orders;
  @Autowired OrderProductionItemsRepository items;
  @Autowired UserRepository users;
  @Autowired OrderReservationLockRepository locks;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager manager;
  @MockitoBean StockQueryService stock;
  UUID order,input,output;
  TransactionTemplate tx;

  @BeforeEach void setup() {
    tx=new TransactionTemplate(manager);
    tx.executeWithoutResult(t->{
      completionEvents.deleteAllInBatch();
      jdbc.update("delete from production_stock_operation");items.deleteAllInBatch();orders.deleteAllInBatch();users.deleteAllInBatch();
      var lock=new OrderReservationLock();lock.setId(1L);locks.saveAndFlush(lock);
      var user=new User();user.setEmail("production@test.com");user.setName("Produção");user.setPassword("test");user.setRole(Role.PRODUCTION);user.setEnabled(true);users.saveAndFlush(user);
      var production=new OrderProduction();production.setUser(user);production.setProductionStatus(ProductionStatus.PENDING);order=orders.saveAndFlush(production).getId();
      input=saveItem(production,ItemType.Input,"20","INSUMO",100).getId();
      var finalItem=saveItem(production,ItemType.Output,"21","NOVO",null);
      finalItem.setWarehouseId(3L);finalItem.setLocation("A-02");finalItem.setLotDescription("Produto fracionado");finalItem.setUnitCost(new BigDecimal("4.50"));
      finalItem.setInvoice("NF123");finalItem.setObservations("Operação teste");output=items.saveAndFlush(finalItem).getId();
    });
    when(stock.lotById(100L)).thenReturn(List.of(new LoteResponseDto(100L,"INSUMO",20L,"20","Erva",null,10,10,LocalDate.now().plusYears(1).toString(),"B","Galpão")));
  }
  OrderProductionItems saveItem(OrderProduction parent,ItemType type,String product,String code,Integer lotId) {
    var item=new OrderProductionItems();item.setOrderProduction(parent);item.setItemType(type);item.setExternalProductId(product);item.setProductName("Erva");item.setUnit("KG");
    item.setQuantity(new BigDecimal("2.500"));item.setUnitWeight(BigDecimal.ONE);item.setLot(code);item.setExternalLotId(lotId);
    item.setDateFabrication(LocalDate.now());item.setDateValidity(LocalDate.now().plusYears(1));return items.saveAndFlush(item);
  }
  @Test void persistsCompletePayloadAndReservesUntilConfirmedThenCompletes() throws Exception {
    var ops=store.prepare(order,true);assertThat(ops).hasSize(2);
    var json=new ObjectMapper();var outgoing=json.readTree(ops.get(0).payload());
    assertThat(outgoing.path("tipo").asText()).isEqualTo("saida");assertThat(outgoing.path("qtde").decimalValue()).isEqualByComparingTo("2.500");
    assertThat(outgoing.path("movimentar_erp").asInt()).isEqualTo(1);
    var incoming=json.readTree(ops.get(1).payload());
    assertThat(incoming.path("deposito").asInt()).isEqualTo(3);assertThat(incoming.path("localizacao").asText()).isEqualTo("A-02");
    assertThat(incoming.path("nf").asText()).isEqualTo("NF123");assertThat(incoming.path("valor_custo_unitario").decimalValue()).isEqualByComparingTo("4.50");
    assertThat(incoming.path("obs").asText()).contains(order.toString(),"Operação teste");
    assertThat(guard.reserved(100L)).isEqualTo(3); // Conservative ceil for existing integer sales stock contract.
    assertThatThrownBy(()->tx.executeWithoutResult(t->guard.editable(order))).hasMessageContaining("não pode ser alterada");
    assertThat(store.claim(input)).isTrue();assertThat(store.claim(input)).isFalse();
    store.result(input,"SUCCEEDED","ok");assertThat(guard.reserved(100L)).isZero();
    store.finish(order);assertThat(orders.findById(order).orElseThrow().getProductionStatus()).isEqualTo(ProductionStatus.IN_PROGRESS);
    assertThat(completionEvents.count()).isZero();
    store.claim(output);store.result(output,"SUCCEEDED","ok");store.finish(order);
    assertThat(orders.findById(order).orElseThrow().getProductionStatus()).isEqualTo(ProductionStatus.COMPLETED);
    assertThat(store.prepare(order,false)).hasSize(2); // Doesn't plan or post again.
    assertThat(completionEvents.count()).isEqualTo(1);
    var completedAt=completionEvents.findAll().getFirst().getCompletedAt();store.finish(order);
    assertThat(completionEvents.count()).isEqualTo(1);assertThat(completionEvents.findAll().getFirst().getCompletedAt()).isEqualTo(completedAt);
  }
  @Test void invalidOutputPreventsAnyInputMovementPlan() {
    tx.executeWithoutResult(t->{var item=items.findById(output).orElseThrow();item.setWarehouseId(null);items.saveAndFlush(item);});
    assertThatThrownBy(()->store.prepare(order,false)).hasMessageContaining("depósito");assertThat(store.operations(order)).isEmpty();
  }
  @Test void duplicateInputLinesAreValidatedTogether() {
    tx.executeWithoutResult(t->{var item=items.findById(input).orElseThrow();item.setQuantity(new BigDecimal("8"));items.saveAndFlush(item);
      var duplicate=saveItem(orders.findById(order).orElseThrow(),ItemType.Input,"20","INSUMO",100);duplicate.setQuantity(new BigDecimal("4"));items.saveAndFlush(duplicate);});
    assertThatThrownBy(()->store.prepare(order,false)).hasMessageContaining("insuficiente");assertThat(store.operations(order)).isEmpty();
  }
  @Test void uncertainRequiresAuditedReconciliationAndCannotBeDiscarded() {
    store.prepare(order,false);store.claim(input);store.result(input,"UNCERTAIN","timeout");
    assertThatThrownBy(()->store.discardPending(order)).hasMessageContaining("lançamentos enviados");
    store.reconcile(order,input,true,"Movimentação 987 conferida no iApp","admin@test.com");
    assertThat(store.operations(order).getFirst().response()).contains("admin@test.com","987","aplicado=true");
    assertThat(store.operations(order).getFirst().state()).isEqualTo("SUCCEEDED");
  }
  @Test void pendingPlanCanBeDiscardedToCorrectData() {
    store.prepare(order,false);store.discardPending(order);assertThat(store.operations(order)).isEmpty();
    tx.executeWithoutResult(t->guard.editable(order));
  }
  @Test void migrationCreatesLedgerAndNewFields() throws Exception {
    try(var connection=java.sql.DriverManager.getConnection("jdbc:h2:mem:production_migration;MODE=PostgreSQL")) {
      connection.createStatement().execute("create table order_production(id UUID primary key)");
      connection.createStatement().execute("create table order_production_items(id UUID primary key)");
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V13__production_stock_integration.sql"));
      try(var result=connection.createStatement().executeQuery("select warehouse_id,location,lot_description,invoice,observations,unit_cost from order_production_items")) {
        assertThat(result.getMetaData().getColumnCount()).isEqualTo(6);
      }
      try(var result=connection.createStatement().executeQuery("select * from production_stock_operation")) {
        assertThat(result.getMetaData().getColumnCount()).isEqualTo(10);
      }
    }
  }

  @Test void emptyPlanCannotCompleteAnOrderOrCreateReportEvent() {
    store.finish(order);assertThat(orders.findById(order).orElseThrow().getProductionStatus()).isEqualTo(ProductionStatus.PENDING);
    assertThat(completionEvents.count()).isZero();
  }

}
