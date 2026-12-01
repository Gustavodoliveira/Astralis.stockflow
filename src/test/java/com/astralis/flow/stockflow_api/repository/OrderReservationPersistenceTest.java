package com.astralis.flow.stockflow_api.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.astralis.flow.stockflow_api.config.JpaConfig;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.Role;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto;
import com.astralis.flow.stockflow_api.service.*;

@DataJpaTest(properties={"spring.flyway.enabled=false","spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({OperationalCompletionRecorder.class,StockAvailabilityService.class, com.astralis.flow.stockflow_api.service.ProductionStockGuard.class,OrderReservationService.class,OrderSeparationService.class,OrderReceiptService.class,OrderReceiptRenderer.class,OrderSyncWriter.class,
    com.astralis.flow.stockflow_api.model.mappers.ExternalOrderMapper.class,JpaConfig.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class OrderReservationPersistenceTest {
  @Autowired OperationalCompletionRepository completionEvents;
  @Autowired OrderReservationService service;
  @Autowired StockAvailabilityService availability;
  @Autowired OrderSyncWriter writer;
  @Autowired OrderSeparationService separation;
  @Autowired OrderReceiptService receiptService;
  @Autowired OrderLotScanRepository scanRepository;
  @Autowired OrderSeparationReceiptRepository receiptRepository;
  @Autowired javax.sql.DataSource dataSource;
  @Autowired ExternalOrderRepository orders;
  @Autowired UserRepository users;
  @Autowired OrderLotReservationRepository reservations;
  @Autowired OrderReservationLockRepository locks;
  @Autowired PlatformTransactionManager manager;
  @MockitoBean StockIntegrationService stock;
  TransactionTemplate tx;
  UUID picker;
  static long externalId;

  @BeforeEach void setup() {
    tx = new TransactionTemplate(manager);
    tx.executeWithoutResult(s -> {
      completionEvents.deleteAllInBatch();
      receiptRepository.deleteAllInBatch();
      reservations.deleteAllInBatch();
      scanRepository.deleteAllInBatch();
      orders.deleteAll(); orders.flush();
      users.deleteAllInBatch();
      var mutex = new OrderReservationLock();mutex.setId(1L);locks.saveAndFlush(mutex);
      var user = new User();user.setName("Separador");user.setEmail("picker@test.com");
      user.setPassword("test");user.setRole(Role.PICKER);user.setEnabled(true);
      picker = users.saveAndFlush(user).getId();
    });
    when(stock.getProductsById(anyString())).thenReturn(List.of());
  }

  UUID order(int... quantities) {
    return tx.execute(s -> {
      var order = new ExternalOrder();order.setExternalId(++externalId);
      order.setNumeroPedido("P"+externalId);order.setCliente(1L);order.setStatus("stock");
      order.setValorTotal(BigDecimal.TEN);order.setItens(new ArrayList<>());
      for (int quantity : quantities) {
        var item = new ExternalOrderItem();item.setExternalOrder(order);item.setExternalItemId(++externalId);
        item.setProduto(20L);item.setQtde(quantity);item.setValorUnitario(BigDecimal.ONE);
        order.getItens().add(item);
      }
      return orders.saveAndFlush(order).getId();
    });
  }

  LoteResponseDto lot(long id, int balance, int days) {
    return new LoteResponseDto(id,"L"+id,20L,"P20","Produto",null,balance,balance,
        LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")).plusDays(days).toString(),"A"+id,"Depósito");
  }
  List<OrderLotReservation> saved() {
    return reservations.findAll();
  }

  @Test void earliestExpiryWinsAndCanSplitAcrossLots() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(2,100,20),lot(1,50,10),lot(3,100,-1)));
    service.assign(order(120),picker);
    assertThat(saved()).hasSize(2);
    assertThat(saved()).filteredOn(r -> r.getExternalLotId()==1L).extracting(OrderLotReservation::getQuantity).containsExactly(50);
    assertThat(saved()).filteredOn(r -> r.getExternalLotId()==2L).extracting(OrderLotReservation::getQuantity).containsExactly(70);
  }

  @Test void repeatedAssignmentDoesNotDoubleReserveAndOtherOrdersSeeOnlyFreeBalance() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var first = order(70);service.assign(first,picker);service.assign(first,picker);
    assertThat(saved()).hasSize(1);
    var second = order(40);
    service.assign(second,picker);
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactlyInAnyOrder(70,30);
    assertThat(orders.findById(second).orElseThrow().getUserId()).isEqualTo(picker);
    service.assign(order(30),picker);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getQuantity).sum()).isEqualTo(100);
  }

  @Test void invalidItemRollsBackWholeAssignment() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id = order(60,-1);
    assertThatThrownBy(() -> service.assign(id,picker)).isInstanceOf(BussinesException.class);
    assertThat(saved()).isEmpty();
    assertThat(orders.findById(id).orElseThrow().getUserId()).isNull();
  }

  @Test void unassignReleasesReservationForAnotherOrder() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id = order(100);service.assign(id,picker);service.unassign(id);
    assertThat(saved()).isEmpty();
    assertThat(orders.findById(id).orElseThrow().getUserId()).isNull();
    service.assign(order(100),picker);
    assertThat(saved()).hasSize(1);
  }

  @Test void failedReassignmentKeepsPreviousReservationAndPicker() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id = order(70);service.assign(id,picker);
    when(stock.getLotesByProductId("20")).thenThrow(new RuntimeException("iApp indisponível"));
    assertThatThrownBy(() -> service.assign(id,picker)).isInstanceOf(BussinesException.class);
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(70);
    assertThat(orders.findById(id).orElseThrow().getUserId()).isEqualTo(picker);
  }

  @Test void missingValidityIsNotUsed() {
    var invalid = new LoteResponseDto(1L,"L1",20L,"P20","Produto",null,100,100,null,"A1","Depósito");
    when(stock.getLotesByProductId("20")).thenReturn(List.of(invalid));
    var id = order(1); service.assign(id,picker);
    assertThat(orders.findById(id).orElseThrow().getUserId()).isEqualTo(picker);
    assertThat(saved()).isEmpty();
  }

  @Test void concurrentOrdersCannotReserveMoreThanTheLotBalance() throws Exception {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var first=order(70);var second=order(70);
    var start=new CountDownLatch(1);
    try(var pool=Executors.newFixedThreadPool(2)) {
      List<Future<Boolean>> attempts=new ArrayList<>();
      for(UUID id:List.of(first,second)) attempts.add(pool.submit(() -> {
        start.await();
        try {service.assign(id,picker);return true;}
        catch(BussinesException e) {return false;}
      }));
      start.countDown();
      int succeeded=0;
      for(var attempt:attempts) if(attempt.get(15,TimeUnit.SECONDS)) succeeded++;
      assertThat(succeeded).isEqualTo(2);
      assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactlyInAnyOrder(70,30);
    }
  }
  @Test void syncKeepsUnchangedReservationsAndInvalidatesChangedQuantities() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(70);service.assign(id,picker);
    var original=tx.execute(status -> orders.findByIdWithItens(id).orElseThrow());
    var product=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Produto(
        original.getItens().get(0).getExternalItemId(),20L,70,BigDecimal.ONE,null,null,null,null,"KG",null,null);
    var dto=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO(
        original.getExternalId(),original.getNumeroPedido(),1L,"stock",null,null,null,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Valores(BigDecimal.ZERO,BigDecimal.TEN),List.of(product));
    writer.saveBatch(List.of(dto),Map.of());
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(70);
    assertThat(orders.findById(id).orElseThrow().getUserId()).isEqualTo(picker);
    var changedProduct=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Produto(
        product.id(),20L,90,BigDecimal.ONE,null,null,null,null,"KG",null,null);
    var changed=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO(
        dto.id(),dto.numeroPedido(),1L,"stock",null,null,null,dto.valores(),List.of(changedProduct));
    writer.saveBatch(List.of(changed),Map.of());
    assertThat(saved()).isEmpty();
    assertThat(orders.findById(id).orElseThrow().getUserId()).isNull();
    service.assign(id,picker);
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(90);
  }

  @Test void migrationBackfillsExistingAssignmentsAndTheyReduceAvailability() throws Exception {
    var active=order(40);var cancelled=order(20);
    tx.executeWithoutResult(s -> {
      for(var id:List.of(active,cancelled)) {
        var o=orders.findByIdWithItens(id).orElseThrow();o.setUserId(picker);
        o.getItens().get(0).setLote("L1");
        if(id.equals(cancelled))o.setStatusInterno("cancelado");
        else o.setStatusInterno("aguardando_conferencia");
      }
    });
    try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
      statement.execute("ALTER TABLE external_order_item DROP COLUMN separation_note");
      statement.execute("DROP TABLE order_lot_reservation");
      statement.execute("DROP TABLE order_reservation_lock");
      statement.execute("DROP TABLE order_lot_scan");
      statement.execute("DROP TABLE order_separation_receipt");
      statement.execute("CREATE ALIAS IF NOT EXISTS uuid_generate_v4 FOR 'java.util.UUID.randomUUID'");
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V8__order_lot_reservations.sql"));
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V9__partial_order_separation.sql"));
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V10__order_scan_audit_and_receipts.sql"));
      statement.execute("ALTER TABLE external_order DROP COLUMN cancelled_at");
      statement.execute("ALTER TABLE external_order DROP COLUMN cancelled_by");
      statement.execute("ALTER TABLE external_order DROP COLUMN cancelled_by_name");
      statement.execute("ALTER TABLE external_order DROP COLUMN cancellation_reason");
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V11__local_order_cancellation.sql"));
      statement.execute("ALTER TABLE external_order DROP COLUMN billed_at");
      statement.execute("ALTER TABLE external_order DROP COLUMN billed_by");
      statement.execute("ALTER TABLE external_order DROP COLUMN billed_by_name");
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
          new org.springframework.core.io.ClassPathResource("db/migration/V12__order_billing_acknowledgement.sql"));
    }
    assertThat(orders.findById(active).orElseThrow().getStatusInterno()).isEqualTo("separado");
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(40);
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    service.assign(order(70),picker);
    service.assign(order(60),picker);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getQuantity).sum()).isEqualTo(100);
  }

  private com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest snapshot(
      UUID id, boolean submit, Integer picked) {
    return tx.execute(s -> {
      var order = orders.findByIdWithItens(id).orElseThrow();
      for(var item:order.getItens())for(var r:item.getReservas()) {
        int amount=picked==null?r.getQuantity():picked;
        if(amount>0 && amount<=r.getQuantity())separation.scan(id,
            new com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest(r.getId(),r.getLote(),amount),
            "picker@test.com",false);
      }
      return new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest(submit,
          order.getItens().stream().map(item ->
            new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Item(
              item.getId(), "Falta de produto", item.getReservas().stream().map(r ->
                new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Reservation(
                  r.getId(), picked == null ? r.getQuantity() : picked)).toList())).toList());
    });
  }

  @Test void partialStockAndZeroStockCanBeSubmittedWithPersistentShortages() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var partial=order(50);service.assign(partial,picker);
    separation.save(partial,snapshot(partial,true,null),"picker@test.com",false);
    assertThat(orders.findById(partial).orElseThrow().getStatusInterno()).isEqualTo("separado_com_pendencias");
    assertThat(orders.findById(partial).orElseThrow().getStatus()).isEqualTo("stock");
    assertThat(saved()).extracting(OrderLotReservation::getSeparatedQuantity).containsExactly(30);
    var empty=order(10);service.assign(empty,picker);
    separation.save(empty,snapshot(empty,true,null),"picker@test.com",false);
    tx.executeWithoutResult(s -> {
      var queue=orders.findSeparated();
      assertThat(queue).extracting(ExternalOrder::getId).containsExactlyInAnyOrder(partial,empty);
      var line=orders.findByIdWithItens(empty).orElseThrow().getItens().get(0);
      assertThat(line.getReservas()).isEmpty();
      assertThat(line.getSeparationNote()).isEqualTo("Falta de produto");
      assertThat(completionEvents.findAll()).hasSize(2).allSatisfy(e -> {assertThat(e.getPickerId()).isEqualTo(picker);assertThat(e.getWithShortage()).isTrue();});
    });
  }

  @Test void draftIsNotListedAsCompletedAndFinishedSeparationRemainsForIapp() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(50);service.assign(id,picker);
    separation.save(id,snapshot(id,false,20),"picker@test.com",false);
    assertThat(orders.findById(id).orElseThrow().getStatusInterno()).isEqualTo("separacao");
    tx.executeWithoutResult(s -> assertThat(orders.findSeparated()).isEmpty());
    assertThat(completionEvents.count()).isZero();
    separation.save(id,snapshot(id,true,null),"picker@test.com",false);
    assertThat(orders.findById(id).orElseThrow().getStatusInterno()).isEqualTo("separado");
    assertThat(orders.findById(id).orElseThrow().getStatus()).isEqualTo("stock");
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(50);
    assertThat(completionEvents.count()).isEqualTo(1);
    var completedAt=completionEvents.findAll().getFirst().getCompletedAt();
    separation.save(id,snapshot(id,true,null),"picker@test.com",false);
    assertThat(completionEvents.count()).isEqualTo(1);
    assertThat(completionEvents.findAll().getFirst().getCompletedAt()).isEqualTo(completedAt);
  }

  @Test void rejectsExcessQuantitiesAndWrongPickerWithoutChangingSavedProgress() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(50);service.assign(id,picker);
    separation.save(id,snapshot(id,false,10),"picker@test.com",false);
    assertThatThrownBy(() -> separation.save(id,snapshot(id,true,51),"picker@test.com",false))
        .isInstanceOf(BussinesException.class);
    tx.executeWithoutResult(s -> {
      var user=new User();user.setName("Outro");user.setEmail("other@test.com");user.setPassword("test");
      user.setEnabled(true);user.setRole(Role.PICKER);users.save(user);
    });
    assertThatThrownBy(() -> separation.save(id,snapshot(id,true,null),"other@test.com",false))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(saved()).extracting(OrderLotReservation::getSeparatedQuantity).containsExactly(10);
  }

  @Test void reassigningPartialOrderKeepsAlreadySeparatedQuantities() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,20,10)));
    var id=order(50);service.assign(id,picker);
    separation.save(id,snapshot(id,false,20),"picker@test.com",false);
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,50,10)));
    service.assign(id,picker);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getQuantity).sum()).isEqualTo(50);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getSeparatedQuantity).sum()).isEqualTo(20);
    assertThatThrownBy(() -> separation.save(id,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest(true,List.of()),
        "picker@test.com",false)).isInstanceOf(BussinesException.class);
  }

  @Test void apiResponseDistinguishesRequestedReservedSeparatedAndMissing() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var id=order(50);service.assign(id,picker);
    separation.save(id,snapshot(id,true,20),"picker@test.com",false);
    var integration=new OrderIntegrationService(
        mock(com.astralis.flow.stockflow_api.client.ExternalApiClient.class),
        new com.fasterxml.jackson.databind.ObjectMapper(),orders,writer,service,separation,stock);
    var response=tx.execute(s -> integration.getOrderById(id));
    var item=response.itens().get(0);
    assertThat(item.qtde()).isEqualTo(50);
    assertThat(item.reservedQuantity()).isEqualTo(30);
    assertThat(item.separatedQuantity()).isEqualTo(20);
    assertThat(item.missingQuantity()).isEqualTo(30);
    assertThat(item.reservas().get(0).separatedQuantity()).isEqualTo(20);
    assertThat(response.statusInterno()).isEqualTo("separado_com_pendencias");
  }

  @Test void replenishmentProtectsPickedStockOnLaterLinesOfSameProduct() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(60,60);service.assign(id,picker);
    var request=tx.execute(s -> {
      var lines=orders.findByIdWithItens(id).orElseThrow().getItens();
      return new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest(false,
          lines.stream().map(item -> new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Item(
              item.getId(),"",item.getReservas().stream().map(r ->
                new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Reservation(
                  r.getId(),r.getQuantity()==40?40:0)).toList())).toList());
    });
    tx.executeWithoutResult(s -> {
      var order=orders.findByIdWithItens(id).orElseThrow();
      for(var item:order.getItens())for(var r:item.getReservas())if(r.getQuantity()==40)
        separation.scan(id,new com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest(r.getId(),r.getLote(),40),"picker@test.com",false);
    });
    separation.save(id,request,"picker@test.com",false);
    service.assign(id,picker);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getQuantity).sum()).isEqualTo(100);
    assertThat(saved().stream().mapToInt(OrderLotReservation::getSeparatedQuantity).sum()).isEqualTo(40);
  }

  @Test void wrongLotIsRejectedAndScanTimestampIsFromServer() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var id=order(20);service.assign(id,picker);
    var reservation=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow().getItens().get(0).getReservas().get(0));
    assertThatThrownBy(() -> separation.scan(id,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest(reservation.getId(),"OUTRO",20),"picker@test.com",false))
        .isInstanceOf(BussinesException.class);
    assertThat(scanRepository.count()).isZero();
    var before=java.time.Instant.now();
    separation.scan(id,new com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest(reservation.getId(),"L1",20),"picker@test.com",false);
    var event=scanRepository.findAll().get(0);
    assertThat(event.getScannedAt()).isAfterOrEqualTo(before.minusMillis(1)).isBeforeOrEqualTo(java.time.Instant.now());
    assertThat(event.getActorId()).isEqualTo(picker);
    assertThat(event.getScannedLot()).isEqualTo(event.getExpectedLot());
  }

  @Test void positiveQuantityCannotBeSavedWithoutAServerValidatedScan() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var id=order(20);service.assign(id,picker);
    var request=tx.execute(s -> {
      var item=orders.findByIdWithItens(id).orElseThrow().getItens().get(0);
      return new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest(true,List.of(
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Item(item.getId(),"",List.of(
          new com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest.Reservation(item.getReservas().get(0).getId(),20)))));
    });
    assertThatThrownBy(() -> separation.save(id,request,"picker@test.com",false)).isInstanceOf(BussinesException.class);
    assertThat(receiptRepository.count()).isZero();
  }

  @Test void submissionCreatesImmutableReceiptAndRescansKeepHistory() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var id=order(20);service.assign(id,picker);
    var request=snapshot(id,true,10);
    separation.save(id,request,"picker@test.com",false);
    byte[] original=receiptService.latest(id);
    snapshot(id,false,20);
    assertThat(scanRepository.count()).isEqualTo(2);
    assertThat(receiptService.latest(id)).isEqualTo(original);
    assertThat(receiptRepository.count()).isEqualTo(1);
  }

  @Test void productSearchRefreshesOnlyTargetProductAndKeepsOtherReservations() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,10,10)));
    var id=order(20,10);
    tx.executeWithoutResult(s -> orders.findByIdWithItens(id).orElseThrow().getItens().get(1).setProduto(30L));
    var otherLot=new com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto(
        2L,"L2",30L,"P30","Outro",null,10,10,LocalDate.now().plusDays(10).toString(),"A2","Depósito");
    when(stock.getLotesByProductId("30")).thenReturn(List.of(otherLot));
    service.assign(id,picker);
    var before=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow().getItens().stream()
        .filter(i -> i.getProduto()==30L).findFirst().orElseThrow().getReservas().get(0).getId());
    var target=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow().getItens().stream()
        .filter(i -> i.getProduto()==20L).findFirst().orElseThrow().getId());
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,20,10)));
    clearInvocations(stock);
    service.refreshProduct(id,target,"picker@test.com",false);
    verify(stock).getLotesByProductId("20");verify(stock,never()).getLotesByProductId("30");
    tx.executeWithoutResult(s -> {
      var lines=orders.findByIdWithItens(id).orElseThrow().getItens();
      assertThat(lines.stream().filter(i -> i.getProduto()==20L).findFirst().orElseThrow().getReservas())
          .extracting(OrderLotReservation::getQuantity).containsExactly(20);
      assertThat(lines.stream().filter(i -> i.getProduto()==30L).findFirst().orElseThrow().getReservas().get(0).getId()).isEqualTo(before);
    });
  }

  @Test void cancellationReleasesStockKeepsAuditAndCannotBeReopenedBySynchronization() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,30,10)));
    var id=order(20);service.assign(id,picker);
    separation.save(id,snapshot(id,true,10),"picker@test.com",false);
    byte[] receipt=receiptService.latest(id);
    var original=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow());
    var product=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow().getItens().get(0).getExternalItemId());
    separation.cancel(id,"Cancelado pelo cliente","picker@test.com",false);
    var cancelled=orders.findById(id).orElseThrow();
    assertThat(cancelled.getStatusInterno()).isEqualTo("cancelado");assertThat(cancelled.getCancelledAt()).isNotNull();
    assertThat(cancelled.getCancellationReason()).isEqualTo("Cancelado pelo cliente");
    assertThat(reservations.count()).isZero();assertThat(scanRepository.count()).isEqualTo(1);
    assertThat(receiptService.latest(id)).isEqualTo(receipt);
    var line=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Produto(product,20L,20,BigDecimal.ONE,null,null,null,null,"KG",null,null);
    var dto=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO(original.getExternalId(),original.getNumeroPedido(),1L,"stock",null,null,null,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Valores(BigDecimal.ZERO,BigDecimal.TEN),List.of(line));
    writer.saveBatch(List.of(dto),Map.of());
    assertThat(orders.findById(id).orElseThrow().getStatusInterno()).isEqualTo("cancelado");
    assertThatThrownBy(() -> service.assign(id,picker)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> service.unassign(id)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> service.refreshProduct(id,UUID.randomUUID(),"picker@test.com",false)).isInstanceOf(BussinesException.class);
    service.assign(order(30),picker);
    assertThat(saved()).extracting(OrderLotReservation::getQuantity).containsExactly(30);
  }

  @Test void onlyTheAssignedPickerOrAdminCanCancel() {
    var id=order(10);
    assertThatThrownBy(() -> separation.cancel(id,"Motivo","picker@test.com",false))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    separation.cancel(id,"Cancelamento administrativo","picker@test.com",true);
    assertThat(orders.findById(id).orElseThrow().getStatusInterno()).isEqualTo("cancelado");
  }

  private void administrator() {
    tx.executeWithoutResult(s -> {
      var admin=new User();admin.setName("Administrador");admin.setEmail("admin@test.com");
      admin.setPassword("test");admin.setRole(Role.ADMIN);admin.setEnabled(true);users.save(admin);
    });
  }

  @Test void billedOrderReleasesOnlyItsHoldsAndKeepsPickedQuantitiesScansAndReceipt() {
    administrator();
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(40);service.assign(id,picker);
    separation.save(id,snapshot(id,true,null),"picker@test.com",false);
    byte[] receipt=receiptService.latest(id);
    UUID reservationId=saved().get(0).getId();
    var next=order(60);
    tx.executeWithoutResult(s -> assertThat(reservations.findOtherReservations(20L,next)).hasSize(1));
    clearInvocations(stock);
    separation.markBilled(id,"admin@test.com");
    verifyNoInteractions(stock);
    var billed=orders.findById(id).orElseThrow();
    assertThat(billed.getStatusInterno()).isEqualTo("faturado");
    assertThat(billed.getBilledAt()).isNotNull();assertThat(billed.getBilledByName()).isEqualTo("Administrador");
    assertThat(saved()).hasSize(1);assertThat(saved().get(0).getId()).isEqualTo(reservationId);
    assertThat(saved().get(0).getSeparatedQuantity()).isEqualTo(40);
    assertThat(scanRepository.count()).isEqualTo(1);assertThat(receiptService.latest(id)).isEqualTo(receipt);
    tx.executeWithoutResult(s -> assertThat(reservations.findOtherReservations(20L,next)).isEmpty());
    // iApp has already deducted 40, so its real remaining balance is 60.
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,60,10)));
    service.assign(next,picker);
    tx.executeWithoutResult(s -> assertThat(orders.findByIdWithItens(next).orElseThrow().getItens().get(0).getReservas())
        .extracting(OrderLotReservation::getQuantity).containsExactly(60));
    separation.markBilled(id,"admin@test.com");
    assertThat(orders.findById(id).orElseThrow().getBilledAt()).isEqualTo(billed.getBilledAt());
  }

  @Test void billingRequiresAdminAndCompletedSeparation() {
    administrator();var id=order(10);
    assertThatThrownBy(() -> separation.markBilled(id,"picker@test.com"))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(() -> separation.markBilled(id,"admin@test.com")).isInstanceOf(BussinesException.class);
    separation.cancel(id,"Cancelado","admin@test.com",true);
    assertThatThrownBy(() -> separation.markBilled(id,"admin@test.com")).isInstanceOf(BussinesException.class);
    assertThat(orders.findById(id).orElseThrow().getBilledAt()).isNull();
  }

  @Test void billedOrderCannotBeEditedOrReopenedBySync() {
    administrator();when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var id=order(40);service.assign(id,picker);
    var request=snapshot(id,true,null);separation.save(id,request,"picker@test.com",false);
    var original=tx.execute(s -> orders.findByIdWithItens(id).orElseThrow());
    var itemId=original.getItens().get(0).getId();var reservationId=saved().get(0).getId();
    separation.markBilled(id,"admin@test.com");
    assertThatThrownBy(() -> service.assign(id,picker)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> service.unassign(id)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> service.refreshProduct(id,itemId,"picker@test.com",false)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> separation.save(id,request,"picker@test.com",false)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> separation.scan(id,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest(reservationId,"L1",1),"picker@test.com",false))
        .isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> separation.cancel(id,"Cancelamento","admin@test.com",true)).isInstanceOf(BussinesException.class);
    var line=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Produto(
        original.getItens().get(0).getExternalItemId(),20L,99,BigDecimal.ONE,null,null,null,null,"KG",null,null);
    var dto=new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO(original.getExternalId(),original.getNumeroPedido(),1L,"stock",null,null,null,
        new com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO.Valores(BigDecimal.ZERO,BigDecimal.TEN),List.of(line));
    writer.saveBatch(List.of(dto),Map.of());
    tx.executeWithoutResult(s -> {
      var current=orders.findByIdWithItens(id).orElseThrow();
      assertThat(current.getStatusInterno()).isEqualTo("faturado");assertThat(current.getItens().get(0).getQtde()).isEqualTo(40);
      assertThat(reservations.findOtherReservations(20L,UUID.randomUUID())).isEmpty();
    });
  }

  @Test void stockConsultationSubtractsActiveReservationsAndReleasesBilledAndCancelledOrders() {
    administrator();when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    var first=order(20);service.assign(first,picker);
    var second=order(30);service.assign(second,picker);
    separation.save(second,snapshot(second,true,null),"picker@test.com",false);
    var all=availability.enrich(List.of(lot(1,100,10))).get(0);
    assertThat(all.saldo()).isEqualTo(100);assertThat(all.reservado()).isEqualTo(50L);assertThat(all.disponivel()).isEqualTo(50L);
    separation.markBilled(second,"admin@test.com");
    var afterBilling=availability.enrich(List.of(lot(1,100,10))).get(0);
    assertThat(afterBilling.reservado()).isEqualTo(20L);assertThat(afterBilling.disponivel()).isEqualTo(80L);
    // Historical/cancelled rows must be excluded even if they still exist.
    tx.executeWithoutResult(s -> orders.findById(first).orElseThrow().setStatusInterno("cancelado"));
    var released=availability.enrich(List.of(lot(1,100,10))).get(0);
    assertThat(released.reservado()).isZero();assertThat(released.disponivel()).isEqualTo(100L);
    assertThat(reservations.count()).isEqualTo(2);
  }

  @Test void availabilityUsesLotIdsAcrossWarehousesAndConservativeLegacyProductCodeMatching() {
    when(stock.getLotesByProductId("20")).thenReturn(List.of(lot(1,100,10)));
    service.assign(order(10),picker);
    var legacy=order(4);
    tx.executeWithoutResult(s -> {
      var parent=orders.findByIdWithItens(legacy).orElseThrow();parent.setUserId(picker);
      var item=parent.getItens().get(0);var r=new OrderLotReservation();
      r.setItem(item);r.setLote("L1");r.setQuantity(4);item.getReservas().add(r);orders.saveAndFlush(parent);
    });
    var lots=List.of(
        new com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto(1L,"L1",20L,"P20","",null,100,100,null,"A","Galpao A",10L),
        new com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto(2L,"L1",20L,"P20","",null,100,100,null,"B","Galpao B",20L),
        new com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto(3L,"L1",30L,"P30","",null,100,100,null,"B","Galpao B",20L));
    var result=availability.enrich(lots);
    assertThat(result).extracting(r -> r.reservado()).containsExactly(14L,4L,0L);
    assertThat(result).extracting(r -> r.disponivel()).containsExactly(86L,96L,100L);
  }

}
