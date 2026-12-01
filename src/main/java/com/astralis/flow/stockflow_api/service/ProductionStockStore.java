package com.astralis.flow.stockflow_api.service;

import java.util.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.enums.*;
import com.astralis.flow.stockflow_api.repository.*;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class ProductionStockStore {
  private final JdbcTemplate jdbc;
  private final ProductionStockGuard guard;
  private final OrderProductionRepository orders;
  private final OrderProductionItemsRepository items;
  private final StockQueryService stock;
  private final ObjectMapper json;
  private final OperationalCompletionRecorder completions;

  public record Operation(UUID itemId,String itemType,String endpoint,String payload,String state,String response) {}

  public List<Operation> operations(UUID id) {
    return jdbc.query("select * from production_stock_operation where order_id=? order by item_type,item_id",
        (r,n)->new Operation(r.getObject("item_id",UUID.class),r.getString("item_type"),r.getString("endpoint"),r.getString("payload"),r.getString("state"),r.getString("response")),id);
  }

  @Transactional
  public List<Operation> prepare(UUID id,boolean moveErp) {
    guard.lock();
    var order=orders.findById(id).orElseThrow(()->new BussinesException("Ordem não encontrada."));
    var existing=operations(id);
    if(!existing.isEmpty())return existing; // Immutable snapshot: retries cannot change parameters.
    if(order.getProductionStatus()==ProductionStatus.CANCELLED || order.getProductionStatus()==ProductionStatus.COMPLETED)
      throw new BussinesException("Ordem encerrada. Produções antigas concluídas não serão movimentadas retroativamente.");
    var lines=items.findByOrderProductionId(id);
    if(lines.stream().noneMatch(i->i.getItemType()==ItemType.Input) || lines.stream().noneMatch(i->i.getItemType()==ItemType.Output))
      throw new BussinesException("Informe ao menos um insumo e um produto final.");
    Map<Long,BigDecimal> required=new HashMap<>();
    for(var item:lines) {
      if(item.getQuantity()==null || item.getQuantity().signum()<=0 || item.getUnitWeight()==null || item.getUnitWeight().signum()<=0)
        throw new BussinesException("Quantidade e peso devem ser positivos.");
      long product;
      try {product=Long.parseLong(item.getExternalProductId());if(product<=0)throw new NumberFormatException();}
      catch(Exception e){throw new BussinesException("ID do produto iApp inválido: "+item.getProductName());}
      if(item.getDateFabrication()==null || item.getDateValidity()==null || item.getDateValidity().isBefore(item.getDateFabrication()))
        throw new BussinesException("Confira fabricação e validade de "+item.getProductName());
      if(item.getLot()==null || item.getLot().isBlank())throw new BussinesException("Informe o código do lote.");
      if(item.getItemType()==ItemType.Input) {
        if(item.getExternalLotId()==null || item.getExternalLotId()<=0)throw new BussinesException("Informe o ID iApp do lote do insumo.");
        var lot=stock.lotById(item.getExternalLotId().longValue()).getFirst();
        if(!Objects.equals(lot.produtoId(),product) || !item.getLot().equals(lot.identificacao()))
          throw new BussinesException("Lote do insumo não corresponde ao produto informado.");
        var expiry=OrderReservationService.expiry(lot.dataValidade());
        if(expiry==null || expiry.isBefore(java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"))))
          throw new BussinesException("Insumo vencido: "+item.getProductName());
        var quantity=required.merge(lot.id(),item.getQuantity(),BigDecimal::add);
        if(quantity.compareTo(BigDecimal.valueOf(lot.disponivel()))>0)
          throw new BussinesException("Saldo disponível insuficiente no lote "+item.getLot());
      } else if(item.getWarehouseId()==null || item.getWarehouseId()<=0 || item.getUnitCost()==null || item.getUnitCost().signum()<0)
        throw new BussinesException("Informe depósito e custo unitário do produto final.");
    }
    for(var item:lines) {
      boolean input=item.getItemType()==ItemType.Input;
      Map<String,Object> body=new LinkedHashMap<>();
      if(input) {
        body.put("tipo","saida");body.put("lote",item.getExternalLotId());body.put("qtde",item.getQuantity());body.put("movimentar_erp",moveErp?1:0);
      } else {
        body.put("produto",Long.parseLong(item.getExternalProductId()));body.put("identificacao",item.getLot());
        body.put("descricao",item.getLotDescription()==null?item.getProductName():item.getLotDescription());
        body.put("qtde",item.getQuantity());body.put("deposito",item.getWarehouseId());body.put("localizacao",item.getLocation());
        body.put("data_fabricacao",item.getDateFabrication()+" 00:00:00");body.put("data_validade",item.getDateValidity()+" 00:00:00");
        body.put("nf",item.getInvoice());body.put("valor_custo_unitario",item.getUnitCost());
        body.put("obs","Stockflow - ordem de produção "+id+(item.getObservations()==null?"":" | "+item.getObservations()));
      }
      String payload;
      try {payload=json.writeValueAsString(body);}catch(Exception e){throw new IllegalStateException(e);}
      jdbc.update("insert into production_stock_operation(item_id,order_id,item_type,lot_id,quantity,endpoint,payload,state,updated_at) values (?,?,?,?,?,?,?,'PENDING',CURRENT_TIMESTAMP)",
          item.getId(),id,item.getItemType().name(),input?item.getExternalLotId():null,item.getQuantity(),
          input?"/apontamentos/estoques/lotes/movimentacoes/cadastro":"/apontamentos/estoques/lotes/cadastro",payload);
    }
    order.setProductionStatus(ProductionStatus.IN_PROGRESS);orders.save(order);
    return operations(id);
  }

  @Transactional
  public void reconcile(UUID orderId,UUID itemId,boolean applied,String evidence,String actor) {
    guard.lock();
    if(evidence==null || evidence.isBlank() || evidence.length()>1000)throw new BussinesException("Informe a evidência da conferência no iApp (até 1000 caracteres).");
    int changed=jdbc.update("update production_stock_operation set state=?,response=coalesce(response,'') || ?,updated_at=CURRENT_TIMESTAMP where order_id=? and item_id=? and (state='UNCERTAIN' or (state='SENDING' and updated_at<?))",
        applied?"SUCCEEDED":"PENDING","\nConferência manual por "+actor+" em "+java.time.Instant.now()+": aplicado="+applied+"; "+evidence,orderId,itemId,java.time.Instant.now().minusSeconds(300));
    if(changed!=1)throw new BussinesException("Somente envios sem confirmação podem ser reconciliados; aguarde 5 minutos se ainda estiver em andamento.");
  }

  @Transactional
  public void discardPending(UUID id) {
    guard.lock();
    if(operations(id).stream().anyMatch(i->!i.state().equals("PENDING")))
      throw new BussinesException("Há lançamentos enviados. Confira a integração antes de alterar a produção.");
    jdbc.update("delete from production_stock_operation where order_id=?",id);
  }

  @Transactional
  public boolean claim(UUID itemId) {
    guard.lock();
    return jdbc.update("update production_stock_operation set state='SENDING',updated_at=CURRENT_TIMESTAMP where item_id=? and state='PENDING'",itemId)==1;
  }
  @Transactional
  public void result(UUID itemId,String state,String response) {
    int changed=jdbc.update("update production_stock_operation set state=?,response=?,updated_at=CURRENT_TIMESTAMP where item_id=? and state='SENDING'",state,response,itemId);
    if(changed!=1)throw new BussinesException("O resultado do envio já foi alterado. Confira a integração.");
    if(state.equals("SUCCEEDED")) {
      var item=items.findById(itemId).orElseThrow();
      if(item.getItemType()==ItemType.Output) {
        try {
          var id=json.readTree(response).path("response").path("id");
          if(id.canConvertToInt() && id.asInt()>0) {item.setExternalLotId(id.asInt());items.save(item);}
        } catch(com.fasterxml.jackson.core.JsonProcessingException ignored) { /* Full original response remains in the ledger. */ }
      }
    }
  }
  @Transactional
  public void finish(UUID id) {
    guard.lock();
    var plan=operations(id);
    if(!plan.isEmpty() && plan.stream().allMatch(i->i.state().equals("SUCCEEDED"))) {
      var order=orders.findById(id).orElseThrow();
      if(order.getProductionStatus()!=ProductionStatus.COMPLETED) {
        order.setProductionStatus(ProductionStatus.COMPLETED);orders.save(order);
        completions.production(id);
      }
    }
  }
}
