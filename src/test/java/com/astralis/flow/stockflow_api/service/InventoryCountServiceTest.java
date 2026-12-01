package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import static com.astralis.flow.stockflow_api.model.entities.InventoryCount.State.*;

class InventoryCountServiceTest {
  InventoryCountStore store=mock(InventoryCountStore.class);
  ExternalApiClient client=mock(ExternalApiClient.class);
  InventoryCountService service=new InventoryCountService(store,client,new ObjectMapper());
  UUID id=UUID.randomUUID();
  void ready(){when(store.prepare(id,"user")).thenReturn(new InventoryCountStore.Submission(id,"{\"produto\":2,\"qtde\":0.125}",false));}
  @Test void successfulResponseRecordsReturnedId() {
    ready();String response="{\"success\":true,\"response\":{\"id\":\"99\"}}";when(client.post(anyString(),any())).thenReturn(response);
    service.register(id,"user");verify(store).result(id,REGISTERED,99L,response);
    verify(client).post(eq("/apontamentos/estoques/lotes/cadastro"),argThat(body->body instanceof java.util.Map<?,?> map && map.get("qtde") instanceof java.math.BigDecimal amount && amount.compareTo(new java.math.BigDecimal("0.125"))==0));
  }
  @Test void timeoutIsUncertainWithoutAutomaticRetry() {
    ready();when(client.post(anyString(),any())).thenThrow(new RuntimeException("timeout"));service.register(id,"user");
    verify(store).result(id,UNCERTAIN,null,null);verify(client,times(1)).post(anyString(),any());
  }
  @Test void successWithoutLotIdNeedsReconciliation() {
    ready();String response="{\"success\":true,\"response\":{}}";when(client.post(anyString(),any())).thenReturn(response);service.register(id,"user");verify(store).result(id,UNCERTAIN,null,response);
  }
  @Test void rejectionIsRecorded() {
    ready();String response="{\"success\":false}";when(client.post(anyString(),any())).thenReturn(response);service.register(id,"user");verify(store).result(id,REJECTED,null,response);
  }
  @Test void secondRegistrationReturnsOriginalWithoutNewPost() {
    when(store.prepare(id,"user")).thenReturn(new InventoryCountStore.Submission(id,null,true));service.register(id,"user");verifyNoInteractions(client);verify(store).get(id);
  }
}
