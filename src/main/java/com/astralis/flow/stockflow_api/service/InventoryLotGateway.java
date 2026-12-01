package com.astralis.flow.stockflow_api.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.*;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import lombok.RequiredArgsConstructor;

/** Uses total physical balance, including zero lots, without sales reservations or integer conversion. */
@Service @RequiredArgsConstructor
public class InventoryLotGateway {
  private final ExternalApiClient client;
  private final ObjectMapper json;
  public record Lot(Long id,Long productId,Long warehouseId,String code,BigDecimal balance,
      String location,String fabricationDate,String expiryDate) {}

  public Optional<Lot> find(Long productId,String code,Long warehouseId) {
    if(productId==null || productId<=0 || warehouseId==null || warehouseId<=0 || code==null || code.isBlank() || code.matches(".*[;|].*"))
      throw new BussinesException("Informe produto, lote e depósito válidos.");
    List<Lot> matches=new ArrayList<>();Set<Long> seen=new HashSet<>();
    for(int page=1;;page++) {
      var root=read(client.getWithParams("/apontamentos/estoques/lotes/lista",Map.of(
          "filters","produtos|"+productId+";depositos|"+warehouseId+";identificacao|"+code.trim(),
          "com_lotes_zerados","1","offset","1000","page",String.valueOf(page))));
      if(!root.path("response").isArray() || !root.path("total").asText().matches("\\d+"))
        throw new BussinesException("Resposta inválida ao consultar lotes no iApp.");
      int total=root.path("total").asInt();
      if(total<0 || total>10000)throw new BussinesException("Paginação inválida ao consultar lotes.");
      for(var node:root.path("response")) {
        if(node.path("produto").asLong(-1)!=productId || node.path("deposito").path("id").asLong(-1)!=warehouseId
            || !code.trim().equals(node.path("identificacao").asText()))continue;
        var lot=lot(node);
        if(seen.add(lot.id()))matches.add(lot);
      }
      if(page>=total)break;
    }
    if(matches.size()>1)throw new BussinesException("Mais de um lote com esse código no mesmo produto e depósito. Confira os cadastros no iApp.");
    return matches.stream().findFirst();
  }
  public Lot get(Long id) {
    var root=read(client.getWithParams("/apontamentos/estoques/lotes/busca/"+id,Map.of()));
    return lot(root.path("response"));
  }
  private Lot lot(JsonNode n) {
    try {
      long id=n.path("id").asLong(-1),product=n.path("produto").asLong(-1),warehouse=n.path("deposito").path("id").asLong(-1);
      if(id<=0 || product<=0 || warehouse<=0 || n.path("saldo").isNull() || n.path("saldo").isMissingNode())throw new IllegalArgumentException();
      return new Lot(id,product,warehouse,n.path("identificacao").asText(),new BigDecimal(n.path("saldo").asText()),
          nullable(n,"localizacao"),nullable(n,"data_fabricacao"),nullable(n,"data_validade"));
    } catch(Exception e){throw new BussinesException("Dados do lote incompletos no iApp. A contagem não foi salva.");}
  }
  private String nullable(JsonNode n,String key) {return n.path(key).isNull() || n.path(key).isMissingNode()?null:n.path(key).asText();}
  private JsonNode read(String response) {
    try {
      var root=json.readTree(response);
      if(root==null || !root.path("success").asBoolean(false))throw new IllegalArgumentException();
      return root;
    } catch(Exception e){throw new BussinesException("Não foi possível confirmar a consulta no iApp. Tente novamente.");}
  }
}
