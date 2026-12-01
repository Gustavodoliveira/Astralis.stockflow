package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;

class InventoryLotGatewayTest {
  ExternalApiClient client=mock(ExternalApiClient.class);
  InventoryLotGateway service=new InventoryLotGateway(client,new ObjectMapper());
  String lot(long id,long product,long warehouse,String code,String balance) {
    return "{\"id\":"+id+",\"produto\":"+product+",\"deposito\":{\"id\":"+warehouse+"},\"identificacao\":\""+code+"\",\"saldo\":"+balance+"}";
  }
  @Test void includesZeroLotsAndPreservesDecimalBalance() {
    when(client.getWithParams(anyString(),anyMap())).thenReturn("{\"success\":true,\"total\":1,\"response\":["+lot(9,2,3,"L1","0.125")+"]}");
    var result=service.find(2L,"L1",3L).orElseThrow();assertThat(result.balance()).isEqualByComparingTo("0.125");
    verify(client).getWithParams(anyString(),argThat(p->p.get("com_lotes_zerados").equals("1") && p.get("filters").equals("produtos|2;depositos|3;identificacao|L1")));
  }
  @Test void checksExactProductCodeAndWarehouseAcrossPages() {
    when(client.getWithParams(anyString(),argThat((Map<String,String> p)->p!=null && p.get("page").equals("1"))))
      .thenReturn("{\"success\":true,\"total\":2,\"response\":["+lot(9,2,4,"L1","1")+","+lot(10,4,3,"L1","1")+","+lot(11,2,3,"L10","1")+"]}");
    when(client.getWithParams(anyString(),argThat((Map<String,String> p)->p!=null && p.get("page").equals("2"))))
      .thenReturn("{\"success\":true,\"total\":2,\"response\":["+lot(12,2,3,"L1","0")+"]}");
    assertThat(service.find(2L,"L1",3L).orElseThrow().id()).isEqualTo(12L);
  }
  @Test void duplicateCodeDoesNotSilentlySelectOne() {
    when(client.getWithParams(anyString(),anyMap())).thenReturn("{\"success\":true,\"total\":1,\"response\":["+lot(9,2,3,"L1","1")+","+lot(10,2,3,"L1","2")+"]}");
    assertThatThrownBy(()->service.find(2L,"L1",3L)).hasMessageContaining("Mais de um lote");
  }
  @Test void queryFailureCannotBeMisreadAsNewLot() {
    for(String response:java.util.List.of("{}","{\"success\":false}","{\"success\":true,\"response\":[]}")) {
      when(client.getWithParams(anyString(),anyMap())).thenReturn(response);
      assertThatThrownBy(()->service.find(2L,"L1",3L)).isInstanceOf(RuntimeException.class);
    }
  }
  @Test void missingBalanceAndFilterInjectionAreRejected() {
    when(client.getWithParams(anyString(),anyMap())).thenReturn("{\"success\":true,\"total\":1,\"response\":["+lot(9,2,3,"L1","null")+"]}");
    assertThatThrownBy(()->service.find(2L,"L1",3L)).hasMessageContaining("incompletos");
    clearInvocations(client);assertThatThrownBy(()->service.find(2L,"L1;produtos|4",3L)).hasMessageContaining("válidos");verifyNoInteractions(client);
  }
}
