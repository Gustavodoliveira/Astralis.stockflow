package com.astralis.flow.stockflow_api.service;

import java.time.*;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.repository.*;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class OperationalCompletionRecorder {
  private final OperationalCompletionRepository events;
  private final UserRepository users;
  private final ProductionStockGuard mutex;
  public static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");

  @Transactional
  public void production(UUID id) { record(OperationalCompletion.Type.PRODUCTION,id,null,null,null); }
  @Transactional
  public void separation(ExternalOrder order,boolean shortage) {
    String name=order.getUserId()==null?null:users.findById(order.getUserId()).map(User::getName).orElse("Separador não identificado");
    record(OperationalCompletion.Type.ORDER,order.getId(),order.getUserId(),name,shortage);
  }
  private void record(OperationalCompletion.Type type,UUID subject,UUID picker,String name,Boolean shortage) {
    mutex.lock();
    if(events.existsByEventTypeAndSubjectId(type,subject))return;
    Instant now=Instant.now();var event=new OperationalCompletion();
    event.setId(UUID.randomUUID());event.setEventType(type);event.setSubjectId(subject);
    event.setCompletedAt(now);event.setCompletedDay(now.atZone(ZONE).toLocalDate());
    event.setPickerId(picker);event.setPickerName(name);event.setWithShortage(shortage);event.setSource("RECORDED");
    events.save(event);
  }
}
