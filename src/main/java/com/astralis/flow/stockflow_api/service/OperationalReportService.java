package com.astralis.flow.stockflow_api.service;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.reports.OperationalReportResponse;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class OperationalReportService {
  private final JdbcTemplate jdbc;
  private static final String PERIOD=" completed_day>=? AND completed_day<=? ";

  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public OperationalReportResponse report(LocalDate start,LocalDate end) {
    if(start==null || end==null || end.isBefore(start))throw new BussinesException("Informe um período válido: a data final deve ser igual ou posterior à inicial.");
    if(ChronoUnit.DAYS.between(start,end)>365)throw new BussinesException("Selecione no máximo 366 dias por consulta.");
    Map<LocalDate,long[]> days=new TreeMap<>();
    for(LocalDate day=start;!day.isAfter(end);day=day.plusDays(1))days.put(day,new long[2]);
    jdbc.query("select completed_day,event_type,count(*) total from operational_completion where "+PERIOD+" group by completed_day,event_type",
        (org.springframework.jdbc.core.RowCallbackHandler) row->{
          var day=row.getDate("completed_day").toLocalDate();
          days.get(day)["PRODUCTION".equals(row.getString("event_type"))?0:1]=row.getLong("total");
        },start,end);
    var daily=days.entrySet().stream().map(e->new OperationalReportResponse.Day(e.getKey(),e.getValue()[0],e.getValue()[1])).toList();
    var byPicker=jdbc.query("""
        select e.picker_id,coalesce(u.name,max(e.picker_name),'Não identificado (histórico)') picker_name,
               count(*) total,sum(case when e.with_shortage=true then 1 else 0 end) shortages
        from operational_completion e left join users u on u.id=e.picker_id
        where e.event_type='ORDER' and e.completed_day>=? and e.completed_day<=?
        group by e.picker_id,u.name order by total desc,picker_name,e.picker_id
        """,(row,n)->new OperationalReportResponse.Picker(row.getObject("picker_id",UUID.class),row.getString("picker_name"),row.getLong("total"),row.getLong("shortages")),start,end);
    long shortages=byPicker.stream().mapToLong(OperationalReportResponse.Picker::withShortages).sum();
    long unattributed=byPicker.stream().filter(p->p.pickerId()==null).mapToLong(OperationalReportResponse.Picker::separatedOrders).sum();
    long historicalProduction=count("select count(*) from operational_completion where event_type='PRODUCTION' and source<>'RECORDED' and "+PERIOD,start,end);
    long historicalOrders=count("select count(*) from operational_completion where event_type='ORDER' and source<>'RECORDED' and "+PERIOD,start,end);
    long undatedProduction=count("select count(*) from order_production p where p.production_status='COMPLETED' and not exists (select 1 from operational_completion e where e.event_type='PRODUCTION' and e.subject_id=p.id)");
    long undatedOrders=count("select count(*) from external_order o where o.status_interno in ('separado','separado_com_pendencias','faturado') and not exists (select 1 from operational_completion e where e.event_type='ORDER' and e.subject_id=o.id)");
    return new OperationalReportResponse(start,end,OperationalCompletionRecorder.ZONE.getId(),Instant.now(),
        daily.stream().mapToLong(OperationalReportResponse.Day::completedProductionOrders).sum(),daily.stream().mapToLong(OperationalReportResponse.Day::separatedOrders).sum(),shortages,daily,byPicker,
        new OperationalReportResponse.History(historicalProduction,historicalOrders,unattributed,undatedProduction,undatedOrders));
  }
  private long count(String sql,Object... args) {return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args));}
}
