package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.model.mappers.external.*;

class StockIntegrationServiceTest {
  ExternalApiClient client=mock(ExternalApiClient.class);
  StockIntegrationService service=new StockIntegrationService(client,new ObjectMapper(),
      new ProductMapper(),new LoteMapper(),new ClientMapper());

  @Test void loadsAllLotPagesInsteadOfStoppingAtFirstPage() {
    when(client.get(contains("page=1&"))).thenReturn("""
        {"success":true,"page":"1","total":2,"response":[{"id":1,"produto":20,"identificacao":"A","saldo":10}]}
        """);
    when(client.get(contains("page=2&"))).thenReturn("""
        {"success":true,"page":"2","total":2,"response":[{"id":2,"produto":20,"identificacao":"B","saldo":20}]}
        """);
    assertThat(service.getLotesByProductId("20")).hasSize(2);
    verify(client,times(2)).get(contains("sort_by=data_validade&sort_type=ASC"));
  }

  @Test void refusesPartialResultsIfAnyPageFails() {
    when(client.get(contains("page=1&"))).thenReturn("""
        {"success":true,"page":"1","total":2,"response":[{"id":1,"produto":20,"identificacao":"A","saldo":10}]}
        """);
    when(client.get(contains("page=2&"))).thenReturn("{\"success\":false,\"code\":\"FAILED\"}");
    assertThatThrownBy(() -> service.getLotesByProductId("20")).isInstanceOf(RuntimeException.class);
  }
}
