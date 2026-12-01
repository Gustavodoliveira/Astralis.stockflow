package com.astralis.flow.stockflow_api.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;

class ProductionStockIntegrationServiceTest {
  ProductionStockStore store=mock(ProductionStockStore.class);
  ExternalApiClient client=mock(ExternalApiClient.class);
  ProductionStockIntegrationService service=new ProductionStockIntegrationService(store,client,new ObjectMapper());
  UUID order=UUID.randomUUID(), input=UUID.randomUUID(), output=UUID.randomUUID();
  ProductionStockStore.Operation op(UUID id,String type,String state) {
    return new ProductionStockStore.Operation(id,type,"/"+type,"{}",state,null);
  }
  @Test void sendsInputsBeforeOutputsAndFinishesOnlyAfterSuccess() {
    when(store.prepare(order,true)).thenReturn(List.of(op(input,"Input","PENDING"),op(output,"Output","PENDING")));
    when(store.claim(any())).thenReturn(true);
    when(client.post(anyString(),any())).thenReturn("{\"success\":true,\"response\":{\"id\":42}}");
    service.complete(order,true);
    var sequence=inOrder(store,client);
    sequence.verify(store).prepare(order,true);
    sequence.verify(store).claim(input);sequence.verify(client).post(eq("/Input"),any());
    sequence.verify(store).result(eq(input),eq("SUCCEEDED"),anyString());
    sequence.verify(store).claim(output);sequence.verify(client).post(eq("/Output"),any());
    sequence.verify(store).result(eq(output),eq("SUCCEEDED"),anyString());
    sequence.verify(store).finish(order);
  }
  @Test void timeoutBlocksBlindRetryAndDoesNotCreateOutputs() {
    when(store.prepare(order,false)).thenReturn(List.of(op(input,"Input","PENDING"),op(output,"Output","PENDING")));
    when(store.claim(input)).thenReturn(true);when(client.post(anyString(),any())).thenThrow(new RuntimeException("timeout"));
    assertThatThrownBy(()->service.complete(order,false)).hasMessageContaining("Reenvio bloqueado");
    verify(store).result(eq(input),eq("UNCERTAIN"),anyString());verify(store,never()).claim(output);verify(store,never()).finish(any());
  }
  @Test void repeatedCompletionSkipsPreviouslyConfirmedMovements() {
    when(store.prepare(order,false)).thenReturn(List.of(op(input,"Input","SUCCEEDED"),op(output,"Output","SUCCEEDED")));
    service.complete(order,false);verifyNoInteractions(client);verify(store).finish(order);
  }
  @Test void restartWithSendingOrUncertainDoesNotPostAgain() {
    for(String state:List.of("SENDING","UNCERTAIN")) {
      when(store.prepare(order,false)).thenReturn(List.of(op(input,"Input",state)));
      assertThatThrownBy(()->service.complete(order,false)).hasMessageContaining("sem confirmação");
    }
    verifyNoInteractions(client);
  }
  @Test void explicitRejectionRemainsRetryableWithoutFinishing() {
    when(store.prepare(order,false)).thenReturn(List.of(op(input,"Input","PENDING")));
    when(store.claim(input)).thenReturn(true);when(client.post(anyString(),any())).thenReturn("{\"success\":false}");
    assertThatThrownBy(()->service.complete(order,false)).hasMessageContaining("recusou");
    verify(store).result(input,"PENDING","{\"success\":false}");verify(store,never()).finish(any());
  }
  @Test void concurrentClaimPreventsDuplicateSend() {
    when(store.prepare(order,false)).thenReturn(List.of(op(input,"Input","PENDING")));
    when(store.claim(input)).thenReturn(false);
    assertThatThrownBy(()->service.complete(order,false)).hasMessageContaining("processada");verifyNoInteractions(client);
  }
}
