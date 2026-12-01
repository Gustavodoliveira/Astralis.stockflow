package com.astralis.flow.stockflow_api.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto;
import com.astralis.flow.stockflow_api.repository.OrderLotReservationRepository;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class StockAvailabilityService {
  private final OrderLotReservationRepository reservations;
  private final ProductionStockGuard production;
  private record LegacyKey(Long product,String code) {}

  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<LoteResponseDto> enrich(List<LoteResponseDto> lots) {
    if(lots.isEmpty())return List.of();
    List<Long> ids=lots.stream().map(LoteResponseDto::id).filter(Objects::nonNull).distinct().toList();
    List<Long> products=lots.stream().map(LoteResponseDto::produtoId).filter(Objects::nonNull).distinct().toList();
    Map<Long,Long> totals=new HashMap<>();Map<LegacyKey,Long> legacy=new HashMap<>();
    for(int from=0;from<ids.size();from+=500) {
      for(var total:reservations.activeTotalsByLot(ids.subList(from,Math.min(from+500,ids.size()))))
        totals.put(total.getLotId(),total.getReserved());
    }
    for(int from=0;from<products.size();from+=500) {
      for(var total:reservations.activeLegacyTotals(products.subList(from,Math.min(from+500,products.size()))))
        legacy.put(new LegacyKey(total.getProductId(),total.getLotCode()),total.getReserved());
    }
    var productionTotals=production.reservedByLots(ids);
    // Legacy assignments do not have an iApp lot ID: match by product and lot code,
    // conservatively across warehouses, as the reservation allocator already does.
    return lots.stream().map(lot -> lot.withAvailability(totals.getOrDefault(lot.id(),0L)
        +legacy.getOrDefault(new LegacyKey(lot.produtoId(),lot.identificacao()),0L)+productionTotals.getOrDefault(lot.id(),0L))).toList();
  }
}
