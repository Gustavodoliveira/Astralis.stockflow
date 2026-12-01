package com.astralis.flow.stockflow_api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.OrderSyncResponse;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.model.dtos.external.client.ClientResponseDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderResponseDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.GetOrdersResponse;
import com.astralis.flow.stockflow_api.model.entities.ExternalOrder;
import com.astralis.flow.stockflow_api.repository.ExternalOrderRepository;

import lombok.AllArgsConstructor;

@Service
@AllArgsConstructor
public class OrderIntegrationService {

  private static final Logger logger = LoggerFactory.getLogger(OrderIntegrationService.class);

  private final ExternalApiClient externalApiClient;
  private final ObjectMapper objectMapper;
  private final ExternalOrderRepository externalOrderRepository;
  private final OrderSyncWriter syncWriter;
  private final OrderReservationService reservationService;
  private final OrderSeparationService separationService;
  private final StockIntegrationService stockIntegrationService;

  @Transactional(readOnly = true)
  public ExternalOrderResponseDTO getOrderById(UUID orderId) {
    ExternalOrder order = externalOrderRepository.findByIdWithItens(orderId)
        .orElseThrow(() -> new RuntimeException("Pedido não encontrado: " + orderId));
    return toResponseDTO(order);
  }

  @Transactional
  public ExternalOrderResponseDTO assignSeparador(UUID orderId, UUID userId) {
    reservationService.assign(orderId, userId);
    return getOrderById(orderId);
  }

  @Transactional
  public ExternalOrderResponseDTO refreshProduct(UUID id, UUID itemId, String email, boolean admin) {
    reservationService.refreshProduct(id,itemId,email,admin);
    return getOrderById(id);
  }

  @Transactional
  public ExternalOrderResponseDTO markBilled(UUID id,String email) {
    return toResponseDTO(separationService.markBilled(id,email));
  }

  @Transactional
  public ExternalOrderResponseDTO cancelOrder(UUID id, String reason, String email, boolean admin) {
    return toResponseDTO(separationService.cancel(id,reason,email,admin));
  }

  @Transactional
  public void unassignSeparador(UUID orderId) {
    reservationService.unassign(orderId);
  }

  @Transactional
  public ExternalOrderResponseDTO saveSeparation(UUID id,
      com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest request,
      String email, boolean admin) {
    return toResponseDTO(separationService.save(id, request, email, admin));
  }

  private ExternalOrderResponseDTO toResponseDTO(ExternalOrder order) {
    List<ExternalOrderResponseDTO.ItemDTO> itens = order.getItens() == null ? List.of()
        : order.getItens().stream()
            .map(item -> new ExternalOrderResponseDTO.ItemDTO(
                item.getId(),
                item.getExternalItemId(),
                item.getProduto(),
                item.getNomeProduto(),
                item.getTipoProduto(),
                item.getQtde(),
                item.getValorUnitario(),
                item.getUnidade(),
                item.getDadosAdicionais(),
                item.getObsItem(),
                item.getPesoBruto(),
                item.getPesoLiquido(),
                item.getLote(),
                item.getDataValidade(),
                item.getLocalizacao(),
                item.getReservas().stream().map(r -> new ExternalOrderResponseDTO.ReservationDTO(
                    r.getId(), r.getExternalLotId(), r.getLote(), r.getQuantity(),
                    r.getDataValidade(), r.getLocalizacao(), r.getSeparatedQuantity(),
                    r.getLastScan() == null ? null : r.getLastScan().getScannedLot(),
                    r.getLastScan() == null ? null : r.getLastScan().getScannedAt(),
                    r.getLastScan() == null ? null : r.getLastScan().getActorName(),
                    r.getLastScan() == null ? 0 : r.getLastScan().getQuantity())).toList(),
                item.getReservas().stream().mapToInt(r -> r.getQuantity()).sum(),
                item.getReservas().stream().mapToInt(r -> r.getSeparatedQuantity()).sum(),
                item.getQtde() - item.getReservas().stream().mapToInt(r -> r.getSeparatedQuantity()).sum(),
                item.getSeparationNote()))
            .toList();

    return new ExternalOrderResponseDTO(
        order.getId(),
        order.getExternalId(),
        order.getNumeroPedido(),
        order.getCliente(),
        order.getNomeCliente(),
        order.getStatus(),
        order.getStatusInterno(),
        order.getXped(),
        order.getEspecieVolumes(),
        order.getQtdeVolumes(),
        order.getDataPrevisao(),
        order.getDataCriacao(),
        order.getDataUltimaAtualizacao(),
        order.getValorFrete(),
        order.getValorTotal(),
        order.getLocalizacao(),
        order.getUserId(),
        itens, order.getCancelledAt(), order.getCancelledByName(), order.getCancellationReason(), order.getBilledAt(), order.getBilledByName());
  }

  @Transactional(readOnly = true)
  public List<ExternalOrderResponseDTO> listSeparated() {
    return externalOrderRepository.findSeparated().stream().map(this::toResponseDTO).toList();
  }

  public static void validatePeriod(LocalDate startDate, LocalDate endDate) {
    if ((startDate == null) != (endDate == null)
        || (startDate != null && startDate.isAfter(endDate))) {
      throw new BussinesException("Informe data inicial e final, em ordem cronológica.");
    }
  }

  @Transactional(readOnly = true)
  public List<ExternalOrderResponseDTO> listOrders(LocalDate startDate, LocalDate endDate) {
    validatePeriod(startDate, endDate);
    return externalOrderRepository.findStockOrders(
        startDate == null ? null : startDate.toString(),
        endDate == null ? null : endDate.plusDays(1).toString())
        .stream().map(this::toResponseDTO).toList();
  }

  // Serializes manual and automatic runs in this API instance.
  public synchronized OrderSyncResponse synchronize(LocalDate startDate, LocalDate endDate) {
    validatePeriod(startDate, endDate);
    String filters = "status|stock";
    if (startDate != null) filters += ";datas.data_criacao|" + startDate + ":" + endDate;
    int page = 1, totalPages = 1, created = 0, updated = 0;
    List<ExternalOrderDTO> batch = new ArrayList<>();
    Map<Long, String> clientNames = new HashMap<>();
    Set<Long> seen = new HashSet<>();
    try {
      do {
        String json = externalApiClient.get("/comercial/pvendas/lista?offset=50&page=" + page
            + "&filters=" + filters + "&sort_by=numero_pedido&sort_type=ASC");
        GetOrdersResponse wrapper = objectMapper.readValue(json, GetOrdersResponse.class);
        if (!Boolean.TRUE.equals(wrapper.success()) || wrapper.response() == null) {
          throw new IllegalStateException("Resposta inválida do iApp: " + wrapper.code());
        }
        if (wrapper.total() == null || wrapper.total() < 0) {
          throw new IllegalStateException("Paginação inválida do iApp.");
        }
        totalPages = wrapper.total(); // iApp total is the number of pages, not records.
        if (wrapper.response().isEmpty() && page < totalPages) {
          throw new IllegalStateException("Página vazia antes do final da consulta iApp.");
        }
        for (ExternalOrderDTO dto : wrapper.response()) {
          if (!"stock".equalsIgnoreCase(dto.status()) || !seen.add(dto.id())) continue;
          batch.add(dto);
        }
        if (batch.size() >= 150 || page >= totalPages) {
          loadClientNames(batch, clientNames);
          var saved = syncWriter.saveBatch(List.copyOf(batch), clientNames);
          created += saved.created();
          updated += saved.updated();
          batch.clear();
        }
        page++;
      } while (page <= totalPages);
      return new OrderSyncResponse(created + updated, created, updated);
    } catch (Exception e) {
      logger.error("Falha após persistir {} pedidos; lotes concluídos podem ser reprocessados com segurança.",
          created + updated, e);
      throw new BussinesException("Sincronização interrompida após " + (created + updated)
          + " pedidos. Tente novamente; os pedidos já salvos não serão duplicados.");
    }
  }

  private void loadClientNames(List<ExternalOrderDTO> batch, Map<Long, String> names) {
    for (ExternalOrderDTO dto : batch) {
      if (names.containsKey(dto.cliente())) continue;
      names.put(dto.cliente(), null);
      try {
        List<ClientResponseDTO> clients = stockIntegrationService.getClientById(String.valueOf(dto.cliente()));
        if (!clients.isEmpty()) {
          var client = clients.get(0);
          names.put(dto.cliente(), client.razaoSocial() != null ? client.razaoSocial() : client.nomeFantasia());
        }
      } catch (Exception e) {
        logger.warn("Não foi possível atualizar o nome do cliente {}.", dto.cliente());
      }
    }
  }

  public String getRawSyncOrders() {
    try {
      String json = externalApiClient.get("/comercial/pvendas/lista?offset=50&page=1&filters=status|stock");
      logger.info("Resposta bruta da API de pedidos: {}", json);
      return json;
    } catch (Exception e) {
      logger.error("Erro ao buscar resposta bruta dos pedidos: {}", e.getMessage(), e);
      throw new RuntimeException("Erro ao buscar resposta bruta dos pedidos", e);
    }
  }
}
