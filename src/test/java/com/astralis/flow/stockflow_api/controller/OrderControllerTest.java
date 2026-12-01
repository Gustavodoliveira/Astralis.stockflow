package com.astralis.flow.stockflow_api.controller;

import static org.mockito.ArgumentMatchers.*;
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
import com.astralis.flow.stockflow_api.config.FilterSecurity;
import com.astralis.flow.stockflow_api.repository.UserRepository;
import com.astralis.flow.stockflow_api.service.*;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.OrderSyncResponse;

@WebMvcTest(OrderController.class)
@Import(FilterSecurity.class)
class OrderControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean OrderIntegrationService orders;
  @MockitoBean OrderSeparationService separation;
  @MockitoBean OrderReceiptService receipts;
  @MockitoBean UserRepository users;
  @MockitoBean JwtService jwt;

  @Test @WithMockUser(roles="ADMIN") void adminCanSync() throws Exception {
    when(orders.synchronize(null,null)).thenReturn(new OrderSyncResponse(2,1,1));
    mvc.perform(post("/orders/sync")).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(1));
  }
  @Test @WithMockUser(roles="PICKER") void pickerCannotSyncOrAssign() throws Exception {
    mvc.perform(post("/orders/sync")).andExpect(status().isForbidden());
    mvc.perform(patch("/orders/"+java.util.UUID.randomUUID()+"/separador")
        .contentType("application/json").content("{\"userId\":\""+java.util.UUID.randomUUID()+"\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(delete("/orders/"+java.util.UUID.randomUUID()+"/separador")).andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }
  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotSync() throws Exception {
    mvc.perform(post("/orders/sync")).andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }
  @Test @WithMockUser(roles="PICKER") void pickerCanReadSavedOrdersWithoutSyncing() throws Exception {
    when(orders.listOrders(null,null)).thenReturn(java.util.List.of());
    mvc.perform(get("/orders")).andExpect(status().isOk());
    verify(orders,never()).synchronize(any(),any());
  }
  @Test @WithMockUser(username="picker@test.com", roles="PICKER") void pickerCanSubmitPartialSeparation() throws Exception {
    var id=java.util.UUID.randomUUID();
    mvc.perform(patch("/orders/"+id+"/separacao").contentType("application/json")
        .content("{\"submitForCheck\":true,\"items\":[{\"itemId\":\""+java.util.UUID.randomUUID()+"\",\"note\":\"Sem lote\",\"reservations\":[]}]}"))
        .andExpect(status().isOk());
    verify(orders).saveSeparation(eq(id),argThat(r -> r.submitForCheck()),eq("picker@test.com"),eq(false));
  }

  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotChangePickerProgress() throws Exception {
    mvc.perform(patch("/orders/"+java.util.UUID.randomUUID()+"/separacao").contentType("application/json").content("{}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(roles="SUPERVISOR") void checkQueueUsesDedicatedEndpoint() throws Exception {
    when(orders.listSeparated()).thenReturn(java.util.List.of());
    mvc.perform(get("/orders/separados")).andExpect(status().isOk());
    verify(orders).listSeparated();
  }

  @Test @WithMockUser(roles="PICKER") void negativePickedQuantityIsRejectedBeforeSaving() throws Exception {
    mvc.perform(patch("/orders/"+java.util.UUID.randomUUID()+"/separacao").contentType("application/json")
        .content("{\"submitForCheck\":true,\"items\":[{\"itemId\":\""+java.util.UUID.randomUUID()+"\",\"reservations\":[{\"reservationId\":\""+java.util.UUID.randomUUID()+"\",\"separatedQuantity\":-1}]}]}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(roles="PICKER") void wrongPickerReceivesForbiddenInsteadOfGenericServerError() throws Exception {
    when(orders.saveSeparation(any(),any(),anyString(),anyBoolean()))
        .thenThrow(new org.springframework.security.access.AccessDeniedException("Pedido de outro separador."));
    mvc.perform(patch("/orders/"+java.util.UUID.randomUUID()+"/separacao").contentType("application/json")
        .content("{\"submitForCheck\":true,\"items\":[{\"itemId\":\""+java.util.UUID.randomUUID()+"\",\"reservations\":[]}]}"))
        .andExpect(status().isForbidden());
  }

  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotRegisterPickerScans() throws Exception {
    mvc.perform(post("/orders/"+java.util.UUID.randomUUID()+"/bipagens").contentType("application/json").content("{}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(separation);
  }

  @Test @WithMockUser(username="picker@test.com",roles="PICKER") void pickerRegistersScanWithAuthenticatedIdentity() throws Exception {
    var id=java.util.UUID.randomUUID();var reservation=java.util.UUID.randomUUID();
    mvc.perform(post("/orders/"+id+"/bipagens").contentType("application/json")
        .content("{\"reservationId\":\""+reservation+"\",\"lot\":\"L1\",\"quantity\":2}"))
        .andExpect(status().isOk());
    verify(separation).scan(eq(id),argThat(r -> r.reservationId().equals(reservation) && r.lot().equals("L1") && r.quantity()==2),eq("picker@test.com"),eq(false));
  }

  @Test @WithMockUser(roles="PICKER") void receiptIsDownloadedAsPdfAttachment() throws Exception {
    var id=java.util.UUID.randomUUID();
    when(receipts.latest(id)).thenReturn("%PDF-test".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    mvc.perform(get("/orders/"+id+"/cupom")).andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf"))
        .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString("attachment")))
        .andExpect(header().string("Cache-Control","no-store"));
  }

  @Test @WithMockUser(roles="PICKER") void scanRequiresPositiveQuantity() throws Exception {
    mvc.perform(post("/orders/"+java.util.UUID.randomUUID()+"/bipagens").contentType("application/json")
        .content("{\"reservationId\":\""+java.util.UUID.randomUUID()+"\",\"lot\":\"L1\",\"quantity\":0}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(separation);
  }

  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotRefreshOrCancelOrders() throws Exception {
    var id=java.util.UUID.randomUUID();
    mvc.perform(post("/orders/"+id+"/itens/"+java.util.UUID.randomUUID()+"/buscar-lotes")).andExpect(status().isForbidden());
    mvc.perform(post("/orders/"+id+"/cancelar").contentType("application/json").content("{\"reason\":\"Motivo\"}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(username="picker@test.com",roles="PICKER") void pickerCanRequestLotsForAnItemInTheirOrder() throws Exception {
    var id=java.util.UUID.randomUUID();var item=java.util.UUID.randomUUID();
    mvc.perform(post("/orders/"+id+"/itens/"+item+"/buscar-lotes")).andExpect(status().isOk());
    verify(orders).refreshProduct(id,item,"picker@test.com",false);
  }

  @Test @WithMockUser(roles="ADMIN") void cancellationRequiresReason() throws Exception {
    mvc.perform(post("/orders/"+java.util.UUID.randomUUID()+"/cancelar").contentType("application/json").content("{\"reason\":\" \"}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(roles="PICKER") void pickerCannotMarkOrdersBilled() throws Exception {
    mvc.perform(post("/orders/"+java.util.UUID.randomUUID()+"/faturado")).andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCannotMarkOrdersBilled() throws Exception {
    mvc.perform(post("/orders/"+java.util.UUID.randomUUID()+"/faturado")).andExpect(status().isForbidden());
    verifyNoInteractions(orders);
  }

  @Test @WithMockUser(username="admin@test.com",roles="ADMIN") void adminCanMarkOrdersBilled() throws Exception {
    var id=java.util.UUID.randomUUID();
    mvc.perform(post("/orders/"+id+"/faturado")).andExpect(status().isOk());
    verify(orders).markBilled(id,"admin@test.com");
  }

}
