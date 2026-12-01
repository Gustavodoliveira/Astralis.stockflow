package com.astralis.flow.stockflow_api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class OrderSyncScheduler {
  private static final Logger log = LoggerFactory.getLogger(OrderSyncScheduler.class);
  private final OrderIntegrationService orders;

  @Scheduled(fixedDelayString = "${orders.sync.interval-ms:1800000}",
      initialDelayString = "${orders.sync.initial-delay-ms:1800000}")
  public void synchronize() {
    try {
      log.info("Sincronização automática concluída: {}", orders.synchronize(null, null));
    } catch (Exception e) {
      log.error("Falha na sincronização automática. A próxima execução tentará novamente.", e);
    }
  }
}
