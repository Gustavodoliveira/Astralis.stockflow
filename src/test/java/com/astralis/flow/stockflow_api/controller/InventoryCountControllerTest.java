package com.astralis.flow.stockflow_api.controller;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.astralis.flow.stockflow_api.config.FilterSecurity;
import com.astralis.flow.stockflow_api.repository.UserRepository;
import com.astralis.flow.stockflow_api.service.*;
import com.astralis.flow.stockflow_api.model.entities.InventoryCount;

@WebMvcTest(InventoryCountController.class) @Import(FilterSecurity.class)
class InventoryCountControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean InventoryCountStore store;
  @MockitoBean InventoryCountService service;
  @MockitoBean InventoryLotGateway lots;
  @MockitoBean UserRepository users;
  @MockitoBean JwtService jwt;
  UUID id=UUID.randomUUID();
  InventoryCount count() {
    var c=new InventoryCount();c.setId(id);c.setProductId(2L);c.setProductName("Erva oficial");c.setCreatedBy(UUID.randomUUID());c.setCreatedByName("Separador");c.setCreatedAt(Instant.parse("2026-12-01T18:30:00Z"));
    c.setCountedQuantity(new BigDecimal("2.125"));c.setState(InventoryCount.State.COUNTED);return c;
  }
  String validBody(){return "{\"clientRequestId\":\"test-attempt-1234567890\",\"productId\":2,\"warehouseId\":3,\"lot\":\"L1\",\"countedQuantity\":2.125,\"fabricationDate\":\"2026-01-01\"}";}
  @Test @WithMockUser(username="picker@test.com",roles="PICKER") void countUsesAuthenticatedPrincipalAndDisplaysProductNameAndAudit() throws Exception {
    when(store.save(any(),eq("picker@test.com"))).thenReturn(count());
    mvc.perform(post("/inventory/counts").contentType("application/json").content(validBody())).andExpect(status().isOk())
      .andExpect(jsonPath("$.productName").value("Erva oficial")).andExpect(jsonPath("$.createdByName").value("Separador"))
      .andExpect(jsonPath("$.createdAt").value("2026-12-01T18:30:00Z")).andExpect(jsonPath("$.countedQuantity").value(2.125));
  }
  @Test @WithMockUser(roles="PICKER") void pickerCannotPublishOrReconcile() throws Exception {
    mvc.perform(post("/inventory/counts/"+id+"/register")).andExpect(status().isForbidden());
    mvc.perform(post("/inventory/counts/"+id+"/reconcile").contentType("application/json").content("{\"applied\":false,\"evidence\":\"Verificado\"}")).andExpect(status().isForbidden());verifyNoInteractions(service,store);
  }
  @Test @WithMockUser(username="production@test.com",roles="PRODUCTION") void productionCanPublish() throws Exception {
    when(service.register(id,"production@test.com")).thenReturn(count());mvc.perform(post("/inventory/counts/"+id+"/register")).andExpect(status().isOk());
  }
  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotReconcileUncertainWrites() throws Exception {
    mvc.perform(post("/inventory/counts/"+id+"/reconcile").contentType("application/json").content("{\"applied\":false,\"evidence\":\"Verificado\"}")).andExpect(status().isForbidden());
  }
  @Test @WithMockUser(username="admin@test.com",roles="ADMIN") void adminCanReconcile() throws Exception {
    when(store.reconcile(id,true,99L,"Lote encontrado","admin@test.com")).thenReturn(count());
    mvc.perform(post("/inventory/counts/"+id+"/reconcile").contentType("application/json").content("{\"applied\":true,\"externalLotId\":99,\"evidence\":\"Lote encontrado\"}")).andExpect(status().isOk());
  }
  @Test @WithMockUser(roles="PICKER") void rejectsMissingProductNegativeQuantityAndTooManyDecimals() throws Exception {
    for(String body:List.of(validBody().replace("\"productId\":2,",""),validBody().replace("2.125","-1"),validBody().replace("2.125","0.1234")))
      mvc.perform(post("/inventory/counts").contentType("application/json").content(body)).andExpect(status().isBadRequest());
    verifyNoInteractions(store);
  }
}
