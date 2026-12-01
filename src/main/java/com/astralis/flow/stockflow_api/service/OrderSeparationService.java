package com.astralis.flow.stockflow_api.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest;
import com.astralis.flow.stockflow_api.model.entities.ExternalOrder;
import com.astralis.flow.stockflow_api.repository.*;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class OrderSeparationService {
  private final ExternalOrderRepository orders;
  private final UserRepository users;
  private final OrderReservationLockRepository locks;
  private final OrderLotScanRepository scans;
  private final OrderReceiptService receipts;
  private final OperationalCompletionRecorder completions;

  @Transactional
  public ExternalOrder save(UUID id, SaveOrderSeparationRequest request, String email, boolean admin) {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Aplique a migration V8."));
    var order = orders.findByIdForAssignment(id)
        .orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    var actor = actor(order,email,admin);
    if (Set.of("cancelado","faturado").contains(order.getStatusInterno()==null ? "" : order.getStatusInterno()))throw new BussinesException("Pedido encerrado no Stockflow.");
    if (!"stock".equalsIgnoreCase(order.getStatus())) throw new BussinesException("Este pedido não está aberto para separação.");
    if (request.items() == null || request.items().size() != order.getItens().size())
      throw new BussinesException("Os itens mudaram. Atualize o pedido antes de salvar.");
    Map<UUID, SaveOrderSeparationRequest.Item> received = new HashMap<>();
    for (var line : request.items()) {
      if (line == null || line.itemId() == null || received.put(line.itemId(), line) != null)
        throw new BussinesException("Itens inválidos ou duplicados.");
    }
    boolean missing = false;
    for (var item : order.getItens()) {
      var line = received.get(item.getId());
      if (line == null || line.reservations() == null || line.reservations().size() != item.getReservas().size())
        throw new BussinesException("Os lotes mudaram. Atualize o pedido antes de salvar.");
      if (line.note() != null && line.note().length() > 500) throw new BussinesException("Observação deve ter até 500 caracteres.");
      Map<UUID, Integer> quantities = new HashMap<>();
      for (var r : line.reservations()) {
        if (r == null || r.reservationId() == null || r.separatedQuantity() == null
            || r.separatedQuantity() < 0 || quantities.put(r.reservationId(), r.separatedQuantity()) != null)
          throw new BussinesException("Quantidades inválidas ou lotes duplicados.");
      }
      long total = 0;
      for (var reservation : item.getReservas()) {
        Integer quantity = quantities.get(reservation.getId());
        if (quantity == null || quantity > reservation.getQuantity())
          throw new BussinesException("A quantidade separada deve estar entre zero e a quantidade reservada do lote.");
        var scan=reservation.getLastScan();
        if(quantity > 0 && (scan == null || !scan.getReservationId().equals(reservation.getId())
            || !scan.getOrderId().equals(order.getId()) || !scan.getItemId().equals(item.getId())
            || !scan.getExpectedLot().equals(reservation.getLote()) || quantity > scan.getQuantity()))
          throw new BussinesException("Bipe o lote indicado antes de confirmar a quantidade separada.");
        reservation.setSeparatedQuantity(quantity);
        total += quantity;
      }
      if (total > item.getQtde()) throw new BussinesException("Quantidade separada maior que a quantidade pedida.");
      missing |= total < item.getQtde();
      item.setSeparationNote(line.note() == null ? null : line.note().trim());
    }
    order.setStatusInterno(request.submitForCheck()
        ? (missing ? "separado_com_pendencias" : "separado") : "separacao");
    // Keep the order open and retain reservations until stock deduction is reconciled.
    var saved=orders.save(order);
    if(request.submitForCheck()) {
      receipts.create(saved,actor);
      completions.separation(saved,missing);
    }
    return saved;
  }
  @Transactional
  public com.astralis.flow.stockflow_api.model.entities.OrderLotScan scan(UUID id,
      com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest request,
      String email, boolean admin) {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Aplique a migration V8."));
    var order=orders.findByIdForAssignment(id).orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    var actor=actor(order,email,admin);
    if(Set.of("cancelado","faturado").contains(order.getStatusInterno()==null ? "" : order.getStatusInterno()))throw new BussinesException("Pedido encerrado no Stockflow.");
    if(!"stock".equalsIgnoreCase(order.getStatus()))throw new BussinesException("Pedido não está aberto para separação.");
    var reservation=order.getItens().stream().flatMap(i -> i.getReservas().stream())
        .filter(r -> r.getId().equals(request.reservationId())).findFirst()
        .orElseThrow(() -> new BussinesException("Reserva não pertence ao pedido ou mudou. Atualize a tela."));
    if(request.lot()==null || !reservation.getLote().equalsIgnoreCase(request.lot().trim()))
      throw new BussinesException("Lote incorreto. Esperado: " + reservation.getLote());
    if(request.quantity()==null || request.quantity()<=0 || request.quantity()>reservation.getQuantity())
      throw new BussinesException("Quantidade da bipagem deve estar entre 1 e a quantidade reservada.");
    var event=new com.astralis.flow.stockflow_api.model.entities.OrderLotScan();
    event.setOrderId(id);event.setItemId(reservation.getItem().getId());event.setReservationId(reservation.getId());
    event.setExpectedLot(reservation.getLote());event.setScannedLot(request.lot().trim());event.setQuantity(request.quantity());
    event.setScannedAt(java.time.Instant.now());event.setActorId(actor.getId());event.setActorName(actor.getName());
    event.setProductName(reservation.getItem().getNomeProduto()==null ? "Produto " + reservation.getItem().getProduto() : reservation.getItem().getNomeProduto());
    event=scans.save(event);reservation.setLastScan(event);
    return event;
  }

  @Transactional
  public ExternalOrder cancel(UUID id,String reason,String email,boolean admin) {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Aplique a migration V8."));
    var order=orders.findByIdForAssignment(id).orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    var actor=users.findByEmail(email).filter(u -> Boolean.TRUE.equals(u.getEnabled()))
        .orElseThrow(() -> new AccessDeniedException("Usuário não autorizado."));
    if(!admin && !actor.getId().equals(order.getUserId()))throw new AccessDeniedException("Somente o separador atribuído pode cancelar este pedido.");
    if("faturado".equals(order.getStatusInterno()))throw new BussinesException("Pedido já faturado. O cancelamento fiscal deve ser tratado no iApp.");
    if("cancelado".equals(order.getStatusInterno()))return order;
    if(reason==null || reason.isBlank() || reason.length()>500)
      throw new BussinesException("Informe o motivo do cancelamento, com até 500 caracteres.");
    for(var item:order.getItens()) {
      item.getReservas().clear();item.setLote(null);item.setDataValidade(null);item.setLocalizacao(null);
    }
    order.setStatusInterno("cancelado");order.setCancelledAt(java.time.Instant.now());
    order.setCancelledBy(actor.getId());order.setCancelledByName(actor.getName());order.setCancellationReason(reason.trim());
    return orders.save(order);
  }

  @Transactional
  public ExternalOrder markBilled(UUID id,String email) {
    locks.lockReservations().orElseThrow(() -> new IllegalStateException("Aplique a migration V8."));
    var actor=users.findByEmail(email).filter(u -> Boolean.TRUE.equals(u.getEnabled())
        && u.getRole()==com.astralis.flow.stockflow_api.model.enums.Role.ADMIN)
        .orElseThrow(() -> new AccessDeniedException("Somente o administrador pode marcar um pedido como faturado."));
    var order=orders.findByIdForAssignment(id).orElseThrow(() -> new BussinesException("Pedido não encontrado."));
    if("faturado".equals(order.getStatusInterno()))return order;
    if(!Set.of("separado","separado_com_pendencias").contains(order.getStatusInterno()==null ? "" : order.getStatusInterno()))
      throw new BussinesException("Conclua a separação antes de marcar o pedido como faturado.");
    order.setStatusInterno("faturado");order.setBilledAt(java.time.Instant.now());
    order.setBilledBy(actor.getId());order.setBilledByName(actor.getName());
    // Keep reservation rows as history; billed orders do not consume availability.
    // The iApp remains the stock source of truth. No stock movement is sent here.
    return orders.save(order);
  }

  private com.astralis.flow.stockflow_api.model.entities.User actor(ExternalOrder order,String email,boolean admin) {
    var actor=users.findByEmail(email).filter(u -> Boolean.TRUE.equals(u.getEnabled()))
        .orElseThrow(() -> new AccessDeniedException("Usuário não autorizado."));
    if(order.getUserId()==null)throw new BussinesException("Atribua um separador antes de salvar a separação.");
    if(!admin && !actor.getId().equals(order.getUserId()))throw new AccessDeniedException("Somente o separador atribuído pode alterar este pedido.");
    return actor;
  }

}
