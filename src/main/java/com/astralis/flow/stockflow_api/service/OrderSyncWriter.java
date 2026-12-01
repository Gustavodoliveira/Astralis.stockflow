package com.astralis.flow.stockflow_api.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.OrderSyncResponse;
import com.astralis.flow.stockflow_api.model.entities.ExternalOrder;
import com.astralis.flow.stockflow_api.model.mappers.ExternalOrderMapper;
import com.astralis.flow.stockflow_api.repository.ExternalOrderRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OrderSyncWriter {
  private final ExternalOrderRepository orders;
  private final ExternalOrderMapper mapper;
  private final com.astralis.flow.stockflow_api.repository.OrderReservationLockRepository locks;

  @Transactional
  public OrderSyncResponse saveBatch(List<ExternalOrderDTO> batch, Map<Long, String> clientNames) {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Aplique a migration V8."));
    int created = 0, updated = 0;
    for (ExternalOrderDTO dto : batch) {
      ExternalOrder order = orders.findByExternalId(dto.id()).orElse(null);
      if (order == null) {
        order = mapper.toEntity(dto);
        created++;
      } else {
        if ("faturado".equals(order.getStatusInterno())) { updated++; continue; }
        if (order.getItens().stream().anyMatch(i -> !i.getReservas().isEmpty()) && planChanged(order, dto)) {
          if (order.getItens().stream().flatMap(i -> i.getReservas().stream()).anyMatch(r -> r.getSeparatedQuantity() > 0))
            throw new com.astralis.flow.stockflow_api.exception.BussinesException(
                "Pedido " + order.getNumeroPedido() + " alterado no iApp com itens já separados. Revise a separação antes de sincronizar.");
          OrderReservationService.clear(order);
        }
        mapper.updateEntity(order, dto);
        updated++;
      }
      String name = clientNames.get(dto.cliente());
      if (name != null) order.setNomeCliente(name);
      orders.save(order);
    }
    return new OrderSyncResponse(created + updated, created, updated);
  }
  private boolean planChanged(ExternalOrder order, ExternalOrderDTO dto) {
    if (dto.produtos() == null || dto.produtos().size() != order.getItens().size()) return true;
    return order.getItens().stream().anyMatch(item -> dto.produtos().stream().noneMatch(product ->
        java.util.Objects.equals(product.id(), item.getExternalItemId())
        && java.util.Objects.equals(product.produto(), item.getProduto())
        && java.util.Objects.equals(product.qtde(), item.getQtde())));
  }
}
