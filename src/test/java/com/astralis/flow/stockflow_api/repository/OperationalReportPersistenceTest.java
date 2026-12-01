package com.astralis.flow.stockflow_api.repository;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.astralis.flow.stockflow_api.config.JpaConfig;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.*;
import com.astralis.flow.stockflow_api.service.*;

@DataJpaTest(properties={"spring.flyway.enabled=false","spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({OperationalReportService.class,OperationalCompletionRecorder.class,ProductionStockGuard.class,JpaConfig.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class OperationalReportPersistenceTest {
  @Autowired OperationalReportService reports;
  @Autowired OperationalCompletionRecorder recorder;
  @Autowired OperationalCompletionRepository events;
  @Autowired UserRepository users;
  @Autowired OrderReservationLockRepository locks;
  @Autowired OrderProductionRepository productions;
  @Autowired ExternalOrderRepository orders;
  @Autowired PlatformTransactionManager manager;
  User picker;
  LocalDate day=LocalDate.of(2026,12,1);
  @BeforeEach void setup() {
    new TransactionTemplate(manager).executeWithoutResult(t->{
      events.deleteAllInBatch();productions.deleteAllInBatch();orders.deleteAllInBatch();users.deleteAllInBatch();
      var lock=new OrderReservationLock();lock.setId(1L);locks.saveAndFlush(lock);
      picker=new User();picker.setEmail("picker@reports.test");picker.setName("Separador A");picker.setPassword("test");picker.setRole(Role.PICKER);picker.setEnabled(true);picker=users.saveAndFlush(picker);
    });
  }
  void event(OperationalCompletion.Type type,LocalDate date,UUID pickerId,String name,Boolean shortage,String source) {
    var e=new OperationalCompletion();e.setId(UUID.randomUUID());e.setSubjectId(UUID.randomUUID());e.setEventType(type);
    e.setCompletedDay(date);e.setCompletedAt(date.atTime(12,0).atZone(OperationalCompletionRecorder.ZONE).toInstant());
    e.setPickerId(pickerId);e.setPickerName(name);e.setWithShortage(shortage);e.setSource(source);events.saveAndFlush(e);
  }
  @Test void totalsAndDailyRowsUseInclusivePeriodAndFillEmptyDays() {
    event(OperationalCompletion.Type.PRODUCTION,day,null,null,null,"RECORDED");event(OperationalCompletion.Type.PRODUCTION,day.plusDays(2),null,null,null,"RECORDED");
    event(OperationalCompletion.Type.PRODUCTION,day.minusDays(1),null,null,null,"RECORDED");
    event(OperationalCompletion.Type.ORDER,day,picker.getId(),picker.getName(),false,"RECORDED");
    event(OperationalCompletion.Type.ORDER,day.plusDays(2),picker.getId(),picker.getName(),true,"RECORDED");
    var report=reports.report(day,day.plusDays(2));assertThat(report.completedProductionOrders()).isEqualTo(2);assertThat(report.separatedOrders()).isEqualTo(2);
    assertThat(report.separatedOrdersWithShortages()).isEqualTo(1);assertThat(report.daily()).hasSize(3);
    assertThat(report.daily().get(1).completedProductionOrders()).isZero();assertThat(report.daily().get(1).separatedOrders()).isZero();
    assertThat(report.byPicker()).hasSize(1);assertThat(report.byPicker().getFirst().separatedOrders()).isEqualTo(2);
    assertThat(report.timeZone()).isEqualTo("America/Sao_Paulo");
  }
  @Test void pickerGroupingUsesIdEvenAfterNameChangeAndKeepsUnattributedHistory() {
    event(OperationalCompletion.Type.ORDER,day,picker.getId(),"Nome antigo",false,"RECORDED");
    event(OperationalCompletion.Type.ORDER,day,picker.getId(),"Nome novo",true,"RECORDED");
    event(OperationalCompletion.Type.ORDER,day,null,"Não identificado (histórico)",null,"LEGACY_RECEIPT");
    var report=reports.report(day,day);assertThat(report.byPicker()).hasSize(2);assertThat(report.byPicker().getFirst().pickerId()).isEqualTo(picker.getId());
    assertThat(report.byPicker().getFirst().separatedOrders()).isEqualTo(2);assertThat(report.history().unattributedSeparatedOrders()).isEqualTo(1);
    assertThat(report.history().historicalSeparatedOrders()).isEqualTo(1);
    assertThat(report.byPicker().stream().mapToLong(p->p.separatedOrders()).sum()).isEqualTo(report.separatedOrders());
  }
  @Test void simultaneousCompletionIsRecordedOnlyOnce() throws Exception {
    UUID production=UUID.randomUUID();var executor=Executors.newFixedThreadPool(2);
    try {
      var one=executor.submit(()->recorder.production(production));var two=executor.submit(()->recorder.production(production));
      one.get(15,TimeUnit.SECONDS);two.get(15,TimeUnit.SECONDS);assertThat(events.count()).isEqualTo(1);
      var e=events.findAll().getFirst();assertThat(e.getCompletedDay()).isEqualTo(e.getCompletedAt().atZone(OperationalCompletionRecorder.ZONE).toLocalDate());
    } finally {executor.shutdownNow();}
  }
  @Test void firstSeparationKeepsOriginalPickerAndShortageAfterReassignment() {
    var order=new ExternalOrder();order.setId(UUID.randomUUID());order.setUserId(picker.getId());
    recorder.separation(order,true);order.setUserId(UUID.randomUUID());recorder.separation(order,false);
    assertThat(events.count()).isEqualTo(1);var saved=events.findAll().getFirst();assertThat(saved.getPickerId()).isEqualTo(picker.getId());assertThat(saved.getWithShortage()).isTrue();
  }
  @Test void legacyCompletedDocumentsWithoutEvidenceAreReportedSeparately() {
    new TransactionTemplate(manager).executeWithoutResult(t->{
      var p=new OrderProduction();p.setUser(picker);p.setProductionStatus(ProductionStatus.COMPLETED);productions.saveAndFlush(p);
      var o=new ExternalOrder();o.setExternalId(999L);o.setNumeroPedido("P999");o.setCliente(1L);o.setStatus("stock");o.setStatusInterno("faturado");o.setValorTotal(BigDecimal.ONE);orders.saveAndFlush(o);
    });
    var report=reports.report(day,day);assertThat(report.completedProductionOrders()).isZero();assertThat(report.separatedOrders()).isZero();
    assertThat(report.history().completedProductionsWithoutDate()).isEqualTo(1);assertThat(report.history().separatedOrdersWithoutDate()).isEqualTo(1);
  }
  @Test void invalidOrExcessiveRangeIsRejected() {
    assertThatThrownBy(()->reports.report(day.plusDays(1),day)).hasMessageContaining("período válido");
    assertThatThrownBy(()->reports.report(day,day.plusDays(366))).hasMessageContaining("366 dias");
    assertThat(reports.report(day,day.plusDays(365)).daily()).hasSize(366);
  }
  @Test void migrationDeduplicatesReceiptsAndUsesSaoPauloDatesWithoutGuessingPicker() throws Exception {
    try(var c=java.sql.DriverManager.getConnection("jdbc:h2:mem:report_migration;MODE=PostgreSQL")) {
      var s=c.createStatement();s.execute("CREATE ALIAS IF NOT EXISTS uuid_generate_v4 FOR 'java.util.UUID.randomUUID'");
      s.execute("create table order_separation_receipt(order_id UUID,created_at TIMESTAMP WITH TIME ZONE)");
      s.execute("create table order_production(id UUID,production_status varchar(30),completed_on date)");
      s.execute("create table production_stock_operation(order_id UUID,state varchar(20),updated_at TIMESTAMP WITH TIME ZONE)");
      var order=UUID.randomUUID();var integrated=UUID.randomUUID();var declared=UUID.randomUUID();var undated=UUID.randomUUID();
      s.execute("insert into order_separation_receipt values ('"+order+"','2026-12-02 02:59:59+00'),('"+order+"','2026-12-03 12:00:00+00')");
      s.execute("insert into order_production values ('"+integrated+"','COMPLETED',null),('"+declared+"','COMPLETED','2026-11-30'),('"+undated+"','COMPLETED',null)");
      s.execute("insert into production_stock_operation values ('"+integrated+"','SUCCEEDED','2026-12-02 03:00:00+00')");
      org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(c,new org.springframework.core.io.ClassPathResource("db/migration/V15__operational_completion_reports.sql"));
      try(var r=s.executeQuery("select completed_day,picker_id,source from operational_completion where event_type='ORDER'")) {assertThat(r.next()).isTrue();assertThat(r.getDate(1).toLocalDate()).isEqualTo(day);assertThat(r.getObject(2)).isNull();assertThat(r.next()).isFalse();}
      try(var r=s.executeQuery("select completed_day from operational_completion where subject_id='"+integrated+"'")) {assertThat(r.next()).isTrue();assertThat(r.getDate(1).toLocalDate()).isEqualTo(day.plusDays(1));}
      try(var r=s.executeQuery("select completed_day,completed_at from operational_completion where subject_id='"+declared+"'")) {assertThat(r.next()).isTrue();assertThat(r.getDate(1).toLocalDate()).isEqualTo(day.minusDays(1));assertThat(r.getObject(2)).isNull();}
      try(var r=s.executeQuery("select count(*) from operational_completion")) {r.next();assertThat(r.getLong(1)).isEqualTo(3);}
    }
  }
}
