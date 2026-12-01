package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.*;
import com.astralis.flow.stockflow_api.repository.*;

class OrderIntegrationServiceTest {
  private final ExternalApiClient client = mock(ExternalApiClient.class);
  private final ObjectMapper json = new ObjectMapper();
  private final OrderSyncWriter writer = mock(OrderSyncWriter.class);
  private final OrderReservationService reservationService = mock(OrderReservationService.class);
  private final OrderIntegrationService service = new OrderIntegrationService(client, json,
      mock(ExternalOrderRepository.class), writer, reservationService, mock(OrderSeparationService.class),
      mock(StockIntegrationService.class));

  @BeforeEach void setup() {
    lenient().when(writer.saveBatch(anyList(), anyMap())).thenAnswer(call -> {
      List<?> batch = call.getArgument(0);
      return new OrderSyncResponse(batch.size(), batch.size(), 0);
    });
  }

  private String page(int page, int total, long first, int count) throws Exception {
    var records = LongStream.range(first, first + count).mapToObj(id ->
        new ExternalOrderDTO(id, "P"+id, 1L, "stock", null, null, null, null, List.of())).toList();
    return json.writeValueAsString(new GetOrdersResponse(true, null, null, ""+page, total, records));
  }

  @Test void processesAllPagesInBatchesOf150() throws Exception {
    for (int p = 1; p <= 4; p++) when(client.get(contains("page="+p+"&")))
        .thenReturn(page(p, 4, (p-1)*50+1, p == 4 ? 12 : 50));
    var result = service.synchronize(null, null);
    assertThat(result.processed()).isEqualTo(162);
    verify(writer).saveBatch(argThat(batch -> batch.size() == 150), anyMap());
    verify(writer).saveBatch(argThat(batch -> batch.size() == 12), anyMap());
    verify(client, times(4)).get(contains("offset=50"));
  }

  @Test void periodUsesIappCreationDateFilterAndStock() throws Exception {
    when(client.get(anyString())).thenReturn(page(1, 1, 1, 1));
    service.synchronize(LocalDate.of(2026,12,1), LocalDate.of(2026,12,2));
    verify(client).get(contains("filters=status|stock;datas.data_criacao|2026-12-01:2026-12-02"));
  }

  @Test void refusesIncompleteOrReversedDatesWithoutCallingIapp() {
    assertThatThrownBy(() -> service.synchronize(LocalDate.now(), null)).isInstanceOf(BussinesException.class);
    assertThatThrownBy(() -> service.synchronize(LocalDate.of(2026,12,2), LocalDate.of(2026,12,1)))
        .isInstanceOf(BussinesException.class);
    verifyNoInteractions(client, writer);
  }

  @Test void rejectsBusinessErrorsEvenWhenHttpSucceeded() {
    when(client.get(anyString())).thenReturn("{\"success\":false,\"code\":\"RATE_LIMIT_EXCEEDED\"}");
    assertThatThrownBy(() -> service.synchronize(null, null)).isInstanceOf(BussinesException.class);
    verifyNoInteractions(writer);
  }

  @Test void unassignDelegatesToReservationService() {
    var id = java.util.UUID.randomUUID();
    service.unassignSeparador(id);
    verify(reservationService).unassign(id);
  }
}
