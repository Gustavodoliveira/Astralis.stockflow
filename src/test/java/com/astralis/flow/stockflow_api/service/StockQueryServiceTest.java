package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.model.mappers.external.*;

class StockQueryServiceTest {
  ExternalApiClient client=mock(ExternalApiClient.class);
  StockIntegrationService stock=mock(StockIntegrationService.class);
  StockAvailabilityService availability=mock(StockAvailabilityService.class);
  StockQueryService query=new StockQueryService(client,new ObjectMapper(),new LoteMapper(),new ProductMapper(),stock,availability);
  @org.junit.jupiter.api.BeforeEach void availability() {when(availability.enrich(anyList())).thenAnswer(call -> call.getArgument(0));}
  String page(int count,String rows) {return "{\"success\":true,\"total\":"+count+",\"response\":["+rows+"]}";}
  String lot(int id,int product,int warehouse) {return "{\"id\":"+id+",\"produto\":"+product+",\"identificacao\":\"ABC\",\"saldo\":10,\"deposito\":{\"id\":"+warehouse+",\"descricao\":\"Galpao "+warehouse+"\"}}";}

  @Test void allWarehousesIsUnfilteredAndLocationUsesEveryPage() {
    when(client.getWithParams(eq("/apontamentos/estoques/lotes/lista"),argThat(p -> p != null && p.get("page").equals("1"))))
        .thenReturn(page(2,lot(1,1,10)));
    when(client.getWithParams(eq("/apontamentos/estoques/lotes/lista"),argThat(p -> p != null && p.get("page").equals("2"))))
        .thenReturn(page(2,lot(2,2,20)));
    var result=query.lots(null,"A1",null,null);
    assertThat(result).extracting(r -> r.depositoId()).containsExactly(10L,20L);
    verify(client,times(2)).getWithParams(anyString(),argThat(p -> p != null && p.get("filters").equals("localizacao|A1") && p.get("offset").equals("1000")));
  }

  @Test void lotCodeAndWarehouseFiltersAreCombinedAndCrossWarehouseRowsAreExcluded() {
    when(client.getWithParams(anyString(),anyMap())).thenReturn(page(1,lot(1,1,10)+","+lot(2,1,20)));
    assertThat(query.lots(" ABC ",null,null,20L)).extracting(r -> r.id()).containsExactly(2L);
    verify(client).getWithParams(anyString(),argThat(p -> p != null && p.get("filters").equals("identificacao|ABC;depositos|20")));
  }

  @Test void loadsAllWarehousePagesAndKeepsDistinctIds() {
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("1"))))
        .thenReturn(page(2,"{\"id\":10,\"descricao\":\"Unidade A\"}"));
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("2"))))
        .thenReturn(page(2,"{\"id\":20,\"descricao\":\"Unidade B\"}"));
    assertThat(query.warehouses()).extracting(StockQueryService.Warehouse::id).containsExactly(10L,20L);
  }

  @Test void selectedWarehouseScopesProductsThroughTheirLots() {
    when(client.getWithParams(eq("/engenharia/produtos/lista"),anyMap()))
        .thenReturn(page(1,"{\"id\":1,\"descricao\":\"Cha A\"},{\"id\":2,\"descricao\":\"Cha B\"}"));
    when(client.getWithParams(eq("/apontamentos/estoques/lotes/lista"),anyMap())).thenReturn(page(1,lot(2,2,20)));
    assertThat(query.products("descricao","Cha",20L)).extracting(r -> r.id()).containsExactly(2L);
    verify(client).getWithParams(eq("/apontamentos/estoques/lotes/lista"),argThat(p -> p != null && p.get("filters").equals("produtos|1,2;depositos|20")));
  }

  @Test void allWarehousesProductSearchKeepsProductsEvenWithoutLotsAndLoadsAllPages() {
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("1"))))
        .thenReturn(page(2,"{\"id\":1,\"descricao\":\"Cha A\"}"));
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("2"))))
        .thenReturn(page(2,"{\"id\":2,\"descricao\":\"Cha B\"}"));
    assertThat(query.products("descricao","Cha",null)).hasSize(2);
    verify(client,never()).getWithParams(eq("/apontamentos/estoques/lotes/lista"),anyMap());
  }

  @Test void failedPageDoesNotReturnPartialSuccessAndInvalidFiltersNeverCallIapp() {
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("1")))).thenReturn(page(2,lot(1,1,10)));
    when(client.getWithParams(anyString(),argThat(p -> p != null && p.get("page").equals("2")))).thenReturn("{\"success\":false}");
    assertThatThrownBy(() -> query.lots("ABC",null,null,null)).isInstanceOf(IllegalStateException.class);
    clearInvocations(client);
    assertThatThrownBy(() -> query.lots(null,null,null,null)).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> query.lots("ABC;depositos|2",null,null,null)).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> query.lots("ABC",null,null,-1L)).isInstanceOf(RuntimeException.class);
    verifyNoInteractions(client);
  }
  @Test void directLotLookupUsesObjectResponseAndIncludesAvailability() {
    when(client.getWithParams(eq("/apontamentos/estoques/lotes/busca/1"),anyMap()))
        .thenReturn("{\"success\":true,\"response\":"+lot(1,1,10)+"}");
    var result=query.lotById(1L);
    assertThat(result).hasSize(1);assertThat(result.get(0).id()).isEqualTo(1L);
    verify(availability).enrich(argThat(rows -> rows.size()==1 && rows.get(0).id()==1L));
  }

}
