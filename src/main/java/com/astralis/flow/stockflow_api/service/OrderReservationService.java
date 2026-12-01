package com.astralis.flow.stockflow_api.service;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.Role;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto;
import com.astralis.flow.stockflow_api.repository.*;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class OrderReservationService {
  private final ExternalOrderRepository orders;
  private final UserRepository users;
  private final OrderLotReservationRepository reservations;
  private final OrderReservationLockRepository locks;
  private final StockIntegrationService stock;
  private final ProductionStockGuard production;

  public void lock() {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Reserva não inicializada: aplique a migration V8."));
  }

  @Transactional
  public void assign(UUID orderId, UUID userId) {
    lock(); // Database lock also covers assignments from other API instances.
    var order = orders.findByIdForAssignment(orderId)
        .orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    var user = users.findById(userId)
        .filter(u -> Boolean.TRUE.equals(u.getEnabled()) && u.getRole() == Role.PICKER)
        .orElseThrow(() -> new BussinesException("Selecione um separador ativo."));
    reserve(order,user,null);
  }

  @Transactional
  public void refreshProduct(UUID orderId, UUID itemId, String email, boolean admin) {
    lock();
    var order=orders.findByIdForAssignment(orderId).orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    var actor=users.findByEmail(email).filter(u -> Boolean.TRUE.equals(u.getEnabled()))
        .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Usuário não autorizado."));
    if(order.getUserId()==null)throw new BussinesException("Atribua um separador antes de buscar lotes.");
    if(!admin && !actor.getId().equals(order.getUserId()))
      throw new org.springframework.security.access.AccessDeniedException("Somente o separador atribuído pode buscar lotes deste pedido.");
    var item=order.getItens().stream().filter(i -> i.getId().equals(itemId)).findFirst()
        .orElseThrow(() -> new BussinesException("Produto não pertence a este pedido."));
    var picker=users.findById(order.getUserId()).orElseThrow(() -> new BussinesException("Separador não encontrado."));
    reserve(order,picker,item.getProduto());
  }

  private void reserve(com.astralis.flow.stockflow_api.model.entities.ExternalOrder order,
      com.astralis.flow.stockflow_api.model.entities.User user, Long targetProduct) {
    if(Set.of("cancelado","faturado").contains(order.getStatusInterno()==null ? "" : order.getStatusInterno()))throw new BussinesException("Pedido encerrado no Stockflow.");
    if (!"stock".equalsIgnoreCase(order.getStatus()))
      throw new BussinesException("Somente pedidos stock podem receber reservas.");
    if (order.getItens() == null || order.getItens().isEmpty())
      throw new BussinesException("Pedido sem produtos para reservar.");
    LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
    Map<Long, List<LoteResponseDto>> lotsByProduct = new HashMap<>();
    Map<Long, com.astralis.flow.stockflow_api.model.dtos.external.products.ProductResponseDTO> details = new HashMap<>();
    Map<Long, Long> usedByLot = new HashMap<>();
    Map<Long,Long> productionUsed=new HashMap<>();
    Map<Long, Map<String, Long>> legacyByProduct = new HashMap<>();
    Map<Long, Map<String, Long>> ownLegacy = new HashMap<>();
    for (var line : order.getItens()) for (var kept : line.getReservas()) {
      if (kept.getSeparatedQuantity() <= 0) continue;
      if (kept.getExternalLotId() != null)
        usedByLot.merge(kept.getExternalLotId(), kept.getSeparatedQuantity().longValue(), Long::sum);
      else ownLegacy.computeIfAbsent(line.getProduto(), k -> new HashMap<>())
          .merge(kept.getLote(), kept.getSeparatedQuantity().longValue(), Long::sum);
    }
    for (var item : order.getItens()) {
      if(targetProduct!=null && !targetProduct.equals(item.getProduto()))continue;
      if (item.getQtde() == null || item.getQtde() <= 0)
        throw new BussinesException("Quantidade inválida no produto " + item.getProduto());
      long productId = item.getProduto();
      if (!lotsByProduct.containsKey(productId)) {
        List<LoteResponseDto> lots;
        try { lots = stock.getLotesByProductId(String.valueOf(productId)); }
        catch (Exception e) { throw new BussinesException("Não foi possível consultar os lotes. Nenhuma reserva foi alterada."); }
        lots = lots.stream().filter(l -> Objects.equals(l.produtoId(), productId)
            && l.saldo() != null && l.saldo() > 0 && l.identificacao() != null
            && expiry(l.dataValidade()) != null && !expiry(l.dataValidade()).isBefore(today))
            .sorted(Comparator.comparing((LoteResponseDto l) -> expiry(l.dataValidade())).thenComparing(LoteResponseDto::id))
            .toList();
        lotsByProduct.put(productId, lots);
        productionUsed.putAll(production.reservedByLots(lots.stream().map(LoteResponseDto::id).toList()));
        Map<String, Long> legacy = new HashMap<>(ownLegacy.getOrDefault(productId, Map.of()));
        for (var existing : reservations.findOtherReservations(productId, order.getId())) {
          if (existing.getExternalLotId() == null) legacy.merge(existing.getLote(), existing.getQuantity().longValue(), Long::sum);
          else usedByLot.merge(existing.getExternalLotId(), existing.getQuantity().longValue(), Long::sum);
        }
        legacyByProduct.put(productId, legacy);
        // Product details are only enrichment; stock lookup must succeed to reserve.
        try {
          var products = stock.getProductsById(String.valueOf(productId));
          if (!products.isEmpty()) {
            details.put(productId, products.get(0));
          }
        } catch (Exception ignored) { /* Keep existing product description. */ }
      }
      if (details.containsKey(productId)) {
        var product = details.get(productId);
        item.setNomeProduto(product.descricao());
        item.setUnidade(product.unidadeMedida());
        item.setTipoProduto(product.tipo());
      }
      // Keep physically separated quantities when replenishing or reassigning the order.
      item.getReservas().removeIf(r -> r.getSeparatedQuantity() == 0);
      long alreadySeparated = 0;
      for (var kept : item.getReservas()) {
        kept.setQuantity(kept.getSeparatedQuantity());
        alreadySeparated += kept.getSeparatedQuantity();
      }
      long remaining = item.getQtde() - alreadySeparated;
      if (remaining < 0) throw new BussinesException("Quantidade separada maior que a quantidade pedida. Revise o pedido.");
      for (var lot : lotsByProduct.get(productId)) {
        if (remaining == 0) break;
        long available = Math.max(0L, lot.saldo().longValue() - productionUsed.getOrDefault(lot.id(),0L) - usedByLot.getOrDefault(lot.id(), 0L)
            - legacyByProduct.get(productId).getOrDefault(lot.identificacao(), 0L));
        int amount = (int) Math.min(available, remaining);
        if (amount == 0) continue;
        var reservation = new OrderLotReservation();
        reservation.setItem(item);
        reservation.setExternalLotId(lot.id());
        reservation.setLote(lot.identificacao());
        reservation.setQuantity(amount);
        reservation.setDataValidade(lot.dataValidade());
        reservation.setLocalizacao(lot.localizacao());
        item.getReservas().add(reservation);
        usedByLot.merge(lot.id(), (long) amount, Long::sum);
        remaining -= amount;
        if (remaining == 0) break;
      }
      var first = item.getReservas().isEmpty() ? null : item.getReservas().get(0);
      item.setLote(first == null ? null : first.getLote());
      item.setDataValidade(first == null ? null : first.getDataValidade());
      item.setLocalizacao(first == null ? null : first.getLocalizacao());
    }
    order.setUserId(user.getId());
    order.setStatusInterno("separacao");
    orders.save(order);
  }

  @Transactional
  public void unassign(UUID orderId) {
    lock();
    var order = orders.findByIdForAssignment(orderId)
        .orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    if(Set.of("cancelado","faturado").contains(order.getStatusInterno()==null ? "" : order.getStatusInterno()))throw new BussinesException("Pedido encerrado no Stockflow.");
    clear(order);
  }

  /** Called under the reservation lock when synchronized product/quantity changes invalidate the plan. */
  public static void clear(ExternalOrder order) {
    if (order.getItens() != null) for (var item : order.getItens()) {
      item.getReservas().clear();
      item.setSeparationNote(null);
      item.setLote(null);
      item.setDataValidade(null);
      item.setLocalizacao(null);
    }
    order.setUserId(null);
    order.setStatusInterno("aguardando_separador");
  }

  static LocalDate expiry(String text) {
    if (text == null || text.isBlank()) return null;
    try {
      if (!text.matches("\\d{4}-\\d{2}-\\d{2}([ T]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?)?")) return null;
      return LocalDate.parse(text.substring(0, 10));
    } catch (DateTimeParseException e) { return null; }
  }
}
