package com.astralis.flow.stockflow_api.service;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.inventory.*;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.model.enums.Role;
import com.astralis.flow.stockflow_api.repository.*;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import static com.astralis.flow.stockflow_api.model.entities.InventoryCount.State.*;

@Service @RequiredArgsConstructor
public class InventoryCountStore {
  private final InventoryCountRepository counts;
  private final UserRepository users;
  private final StockIntegrationService catalog;
  private final StockQueryService stock;
  private final InventoryLotGateway lots;
  private final ProductionStockGuard mutex;
  private final ObjectMapper json;

  public InventoryCount get(UUID id) {return counts.findById(id).orElseThrow(()->new EntityNotFoundException("Contagem não encontrada."));}
  public Page<InventoryCount> list(int page) {
    if(page<0)throw new BussinesException("Página inválida.");
    return counts.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(page,30));
  }
  private User actor(String email) {
    return users.findByEmail(email).filter(u->Boolean.TRUE.equals(u.getEnabled()))
        .orElseThrow(()->new org.springframework.security.access.AccessDeniedException("Usuário não autorizado."));
  }
  private void canRegister(User user) {
    if(!Set.of(Role.ADMIN,Role.SUPERVISOR,Role.PRODUCTION).contains(user.getRole()))
      throw new org.springframework.security.access.AccessDeniedException("Somente administração, supervisão ou produção pode cadastrar lotes no iApp.");
  }
  @Transactional
  public InventoryCount save(SaveInventoryCountRequest request,String email) {
    mutex.lock();var user=actor(email);
    String fingerprint;
    try {fingerprint=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(Arrays.asList(request.productId(),request.lot(),request.warehouseId(),request.countedQuantity(),request.location(),request.lotDescription(),
        request.fabricationDate()==null?null:request.fabricationDate().toString(),request.expiryDate()==null?null:request.expiryDate().toString(),request.invoice(),request.observations(),request.unitCost()))));}
    catch(Exception e){throw new IllegalStateException(e);}
    var duplicate=counts.findByCreatedByAndClientRequestId(user.getId(),request.clientRequestId());
    if(duplicate.isPresent()) {
      if(!duplicate.get().getRequestFingerprint().equals(fingerprint))throw new BussinesException("Esta tentativa já foi salva com outros dados. Abra uma nova contagem.");
      return duplicate.get();
    }
    if(request.fabricationDate()!=null && request.expiryDate()!=null && request.expiryDate().isBefore(request.fabricationDate()))
      throw new BussinesException("A validade deve ser igual ou posterior à fabricação.");
    var product=catalog.getProductsById(request.productId().toString()).stream().filter(p->request.productId().equals(p.id()))
        .findFirst().orElseThrow(()->new BussinesException("Produto não encontrado no iApp."));
    var warehouse=stock.warehouses().stream().filter(w->request.warehouseId().equals(w.id())).findFirst()
        .orElseThrow(()->new BussinesException("Depósito não encontrado no iApp."));
    var existing=lots.find(request.productId(),request.lot(),request.warehouseId());
    var c=new InventoryCount();c.setId(UUID.randomUUID());c.setClientRequestId(request.clientRequestId());c.setRequestFingerprint(fingerprint);
    c.setProductId(product.id());c.setProductName(product.descricao());c.setUnit(product.unidadeMedida());
    c.setWarehouseId(warehouse.id());c.setWarehouseName(warehouse.descricao()==null?warehouse.identificacao():warehouse.descricao());
    c.setLot(request.lot().trim());c.setCountedQuantity(request.countedQuantity());c.setNewLot(existing.isEmpty());
    c.setSystemQuantity(existing.map(InventoryLotGateway.Lot::balance).orElse(BigDecimal.ZERO));
    c.setDifference(request.countedQuantity().subtract(c.getSystemQuantity()));
    existing.ifPresent(l->c.setExternalLotId(l.id()));
    c.setLocation(request.location());c.setLotDescription(request.lotDescription());c.setFabricationDate(request.fabricationDate());
    c.setExpiryDate(request.expiryDate());c.setInvoice(request.invoice());c.setObservations(request.observations());c.setUnitCost(request.unitCost());
    c.setCreatedBy(user.getId());c.setCreatedByName(user.getName());c.setCreatedAt(Instant.now());c.setState(existing.isPresent()?COUNTED:READY);
    return counts.saveAndFlush(c);
  }

  public record Submission(UUID id,String payload,boolean alreadyRegistered) {}
  @Transactional
  public Submission prepare(UUID id,String email) {
    mutex.lock();var user=actor(email);canRegister(user);var c=get(id);
    if(c.getState()==REGISTERED)return new Submission(id,null,true);
    if(!c.isNewLot() || c.getState()==COUNTED)throw new BussinesException("Este lote já existe. A contagem não gera ajuste automático de estoque.");
    if(c.getState()==SENDING || c.getState()==UNCERTAIN)throw new BussinesException("Envio sem confirmação ou em andamento. Confira no iApp antes de tentar novamente.");
    if(c.getCountedQuantity().signum()<=0 || c.getUnitCost()==null)throw new BussinesException("Para cadastrar um novo lote, informe quantidade positiva e custo unitário na contagem.");
    if(counts.existsByProductIdAndWarehouseIdAndLotAndNewLotTrueAndStateInAndIdNot(c.getProductId(),c.getWarehouseId(),c.getLot(),List.of(SENDING,UNCERTAIN,REGISTERED),id)
        || lots.find(c.getProductId(),c.getLot(),c.getWarehouseId()).isPresent())
      throw new BussinesException("Este lote já existe ou possui outro cadastro em processamento. Confira o histórico.");
    c.setRegisteredBy(user.getId());c.setRegisteredByName(user.getName());c.setSubmittedAt(Instant.now());
    Map<String,Object> body=new LinkedHashMap<>();body.put("produto",c.getProductId());body.put("identificacao",c.getLot());
    body.put("descricao",c.getLotDescription()==null || c.getLotDescription().isBlank()?c.getProductName():c.getLotDescription());
    body.put("qtde",c.getCountedQuantity());body.put("deposito",c.getWarehouseId());body.put("localizacao",c.getLocation());
    body.put("data_fabricacao",c.getFabricationDate()==null?null:c.getFabricationDate()+" 00:00:00");
    body.put("data_validade",c.getExpiryDate()==null?null:c.getExpiryDate()+" 00:00:00");
    body.put("nf",c.getInvoice());body.put("valor_custo_unitario",c.getUnitCost());
    var fmt=DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss XXX").withZone(ZoneId.of("America/Sao_Paulo"));
    body.put("obs","Stockflow - registro "+c.getId()+" | Contado por "+c.getCreatedByName()+" ("+c.getCreatedBy()+") em "+fmt.format(c.getCreatedAt())
        +" | Cadastro enviado por "+user.getName()+" ("+user.getId()+") em "+fmt.format(c.getSubmittedAt())
        +(c.getObservations()==null?"":" | "+c.getObservations()));
    try {c.setPayload(json.writeValueAsString(body));}catch(Exception e){throw new IllegalStateException(e);}
    c.setState(SENDING);counts.saveAndFlush(c);return new Submission(id,c.getPayload(),false);
  }
  @Transactional
  public InventoryCount result(UUID id,InventoryCount.State state,Long externalId,String response) {
    mutex.lock();var c=get(id);
    if(c.getState()!=SENDING)throw new BussinesException("O envio já foi atualizado. Recarregue a contagem.");
    c.setState(state);c.setExternalResponse(response);
    if(state==REGISTERED) {c.setExternalLotId(externalId);c.setRegisteredAt(Instant.now());}
    return counts.saveAndFlush(c);
  }
  @Transactional
  public InventoryCount reconcile(UUID id,boolean applied,Long externalId,String evidence,String email) {
    mutex.lock();var user=actor(email);
    if(user.getRole()!=Role.ADMIN)throw new org.springframework.security.access.AccessDeniedException("Somente administrador pode conferir envios sem confirmação.");
    var c=get(id);
    if(c.getState()!=UNCERTAIN && !(c.getState()==SENDING && c.getSubmittedAt().isBefore(Instant.now().minusSeconds(300))))
      throw new BussinesException("Aguarde o envio terminar. Para envios interrompidos, aguarde ao menos 5 minutos.");
    if(evidence==null || evidence.isBlank() || evidence.length()>1000)throw new BussinesException("Informe a evidência da conferência no iApp.");
    if(applied) {
      if(externalId==null || externalId<=0)throw new BussinesException("Informe o ID do lote criado no iApp.");
      var lot=lots.get(externalId);
      if(!c.getProductId().equals(lot.productId()) || !c.getWarehouseId().equals(lot.warehouseId()) || !c.getLot().equals(lot.code()))
        throw new BussinesException("O lote informado não corresponde ao produto, código e depósito desta contagem.");
      c.setExternalLotId(externalId);c.setRegisteredAt(Instant.now());c.setState(REGISTERED);
    } else {c.setState(READY);}
    c.setReconciledBy(user.getId());c.setReconciledByName(user.getName());c.setReconciledAt(Instant.now());c.setReconciliationEvidence(evidence);
    return counts.saveAndFlush(c);
  }
}
