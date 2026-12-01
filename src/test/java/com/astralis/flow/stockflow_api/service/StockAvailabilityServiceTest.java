package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import com.astralis.flow.stockflow_api.repository.OrderLotReservationRepository;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.*;

class StockAvailabilityServiceTest {
  OrderLotReservationRepository repository=mock(OrderLotReservationRepository.class);
  StockAvailabilityService service=new StockAvailabilityService(repository,org.mockito.Mockito.mock(ProductionStockGuard.class));

  @Test void availableNeverGoesNegativeAndRawBalanceRemainsUnchanged() {
    var sum=mock(OrderLotReservationRepository.ReservationTotal.class);
    when(sum.getLotId()).thenReturn(1L);when(sum.getReserved()).thenReturn(15L);
    when(repository.activeTotalsByLot(anyCollection())).thenReturn(List.of(sum));
    var raw=new LoteResponseDto(1L,"ABC",10L,"P10","",null,10,10,null,"A","Galpao");
    var result=service.enrich(List.of(raw)).get(0);
    assertThat(result.saldo()).isEqualTo(10);assertThat(result.reservado()).isEqualTo(15L);assertThat(result.disponivel()).isZero();
    var described=LoteWithProductResponseDto.from(result,"Produto");
    assertThat(described.reservado()).isEqualTo(15L);assertThat(described.disponivel()).isZero();
  }

  @Test void missingOrNegativeIappBalancesNeverProduceFreeStock() {
    var unknown=new LoteResponseDto(1L,"ABC",10L,"P10","",null,0,null,null,"A","Galpao");
    var negative=new LoteResponseDto(2L,"DEF",10L,"P10","",null,0,-5,null,"A","Galpao");
    assertThat(service.enrich(List.of(unknown,negative))).extracting(LoteResponseDto::disponivel).containsExactly(0L,0L);
  }

  @Test void emptySearchDoesNotQueryReservations() {
    assertThat(service.enrich(List.of())).isEmpty();verifyNoInteractions(repository);
  }
}
