package com.astralis.flow.stockflow_api.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.astralis.flow.stockflow_api.config.*;
import com.astralis.flow.stockflow_api.service.*;
import com.astralis.flow.stockflow_api.repository.UserRepository;

@WebMvcTest(StockController.class) @Import(FilterSecurity.class)
class StockControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean StockQueryService query;
  @MockitoBean StockIntegrationService stock;
  @MockitoBean ExternalApiConfig config;
  @MockitoBean JwtService jwt;
  @MockitoBean UserRepository users;

  @Test @WithMockUser(roles="PICKER") void lotCodeSearchAcceptsWarehouseAndReturnsResults() throws Exception {
    var lot=new com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto(1L,"ABC",1L,"P1","",null,10,10,null,"A","Galpao",20L).withAvailability(3);
    when(query.describedLots("ABC",null,null,20L)).thenReturn(java.util.List.of(
        com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteWithProductResponseDto.from(lot,"Produto")));
    mvc.perform(get("/stock/lotes").param("identificacao","ABC").param("depositoId","20")).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].saldo").value(10)).andExpect(jsonPath("$[0].reservado").value(3))
        .andExpect(jsonPath("$[0].disponivel").value(7));
    verify(query).describedLots("ABC",null,null,20L);
  }
  @Test @WithMockUser(roles="PICKER") void productAndWarehouseSearchIsAvailableToAuthenticatedUsers() throws Exception {
    when(query.products("descricao","Cha",20L)).thenReturn(java.util.List.of());
    mvc.perform(get("/stock/produtos").param("descricao","Cha").param("depositoId","20")).andExpect(status().isOk());
    verify(query).products("descricao","Cha",20L);
  }
  @Test @WithMockUser(roles="ADMIN") void omittedWarehouseMeansAllAndWarehouseListIsAvailable() throws Exception {
    when(query.describedLots(null,"A1",null,null)).thenReturn(java.util.List.of());
    when(query.warehouses()).thenReturn(java.util.List.of());
    mvc.perform(get("/stock/lotes").param("localizacao","A1")).andExpect(status().isOk());
    mvc.perform(get("/stock/depositos")).andExpect(status().isOk());
    verify(query).describedLots(null,"A1",null,null);
  }
}
