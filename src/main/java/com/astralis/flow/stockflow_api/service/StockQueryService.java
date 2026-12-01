package com.astralis.flow.stockflow_api.service;

import java.util.*;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.*;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.*;
import com.astralis.flow.stockflow_api.model.dtos.external.products.*;
import com.astralis.flow.stockflow_api.model.mappers.external.*;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class StockQueryService {
  private final ExternalApiClient client;
  private final ObjectMapper json;
  private final LoteMapper lots;
  private final ProductMapper products;
  private final StockIntegrationService stock;
  private final StockAvailabilityService availability;
  public record Warehouse(Long id,String identificacao,String descricao,String status) {}

  public List<Warehouse> warehouses() {
    List<Warehouse> result=new ArrayList<>();Set<Long> seen=new HashSet<>();
    int page=1,total;
    do {
      var root=read(client.getWithParams("/configuracoes/depositos/lista",Map.of("offset","50","page",String.valueOf(page),"sort_by","descricao","sort_type","ASC")));
      total=validate(root,page);
      for(var node:root.get("response")) {
        long id=node.path("id").asLong(-1);
        if(id>0 && seen.add(id)) result.add(new Warehouse(id,value(node,"identificacao"),value(node,"descricao"),value(node,"status")));
      }
      page++;
    } while(page<=total);
    return result;
  }

  public List<LoteResponseDto> lots(String identification,String location,Long productId,Long warehouseId) {
    positive(productId);positive(warehouseId);
    String code=criterion(identification),place=criterion(location);
    if(code==null && place==null && productId==null)throw new BussinesException("Informe produto, lote ou localização.");
    List<String> filters=new ArrayList<>();
    if(code!=null)filters.add("identificacao|"+code);
    if(place!=null)filters.add("localizacao|"+place);
    if(productId!=null)filters.add("produtos|"+productId);
    return availability.enrich(fetchLots(filters,warehouseId));
  }

  private List<LoteResponseDto> fetchLots(List<String> criteria,Long warehouseId) {
    List<String> filters=new ArrayList<>(criteria);
    if(warehouseId!=null)filters.add("depositos|"+warehouseId);
    List<LoteResponseDto> result=new ArrayList<>();Set<Long> seen=new HashSet<>();
    int page=1,total;
    do {
      var root=read(client.getWithParams("/apontamentos/estoques/lotes/lista",Map.of(
          "offset","1000","page",String.valueOf(page),"filters",String.join(";",filters),
          "sort_by","data_validade","sort_type","ASC","com_lotes_zerados",
          criteria.stream().anyMatch(f -> f.startsWith("produtos|")) ? "0" : "1")));
      total=validate(root,page);
      try {
        for(var node:root.get("response")) {
          var lot=lots.toResponseDTO(json.treeToValue(node,GetLote.class));
          if(lot.id()!=null && seen.add(lot.id()) && (warehouseId==null || warehouseId.equals(lot.depositoId())))result.add(lot);
        }
      } catch(Exception e) {throw new IllegalStateException("Resposta de lotes inválida do iApp.",e);}
      page++;
    } while(page<=total);
    return result;
  }

  public List<LoteResponseDto> lotById(Long id) {
    positive(id);
    if(id==null)throw new BussinesException("Informe o lote.");
    var root=read(client.getWithParams("/apontamentos/estoques/lotes/busca/"+id,Map.of()));
    if(root==null || !root.path("success").asBoolean(false) || !root.path("response").isObject())
      throw new IllegalStateException("Não foi possível consultar o lote no iApp.");
    try {return availability.enrich(List.of(lots.toResponseDTO(json.treeToValue(root.get("response"),GetLote.class))));}
    catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Lote inválido.",e);}
  }

  public List<LoteWithProductResponseDto> describedLots(String code,String location,Long productId,Long warehouseId) {
    Map<Long,String> names=new HashMap<>();
    return lots(code,location,productId,warehouseId).stream().map(lot -> {
      if(lot.produtoId()!=null && !names.containsKey(lot.produtoId())) {
        String name=null;
        try {var found=stock.getProductsById(lot.produtoId().toString());if(!found.isEmpty())name=found.get(0).descricao();}
        catch(Exception ignored) { /* Lot information remains useful even if product enrichment fails. */ }
        names.put(lot.produtoId(),name);
      }
      return LoteWithProductResponseDto.from(lot,names.get(lot.produtoId()));
    }).toList();
  }

  public List<ProductResponseDTO> products(String field,String text,Long warehouseId) {
    positive(warehouseId);String search=criterion(text);
    if(search==null)throw new BussinesException("Informe o produto para pesquisar.");
    if(!Set.of("descricao","identificacao").contains(field))throw new BussinesException("Filtro de produto inválido.");
    List<ProductResponseDTO> result=new ArrayList<>();Set<Long> seen=new HashSet<>();
    int page=1,total;
    do {
      var root=read(client.getWithParams("/engenharia/produtos/lista",Map.of("offset","50","page",String.valueOf(page),"filters",field+"|"+search)));
      total=validate(root,page);
      try {for(var node:root.get("response")) {
        var product=products.toResponseDTO(json.treeToValue(node,GetProducts.class));
        if(product.id()!=null && seen.add(product.id()))result.add(product);
      }} catch(Exception e) {throw new IllegalStateException("Resposta de produtos inválida do iApp.",e);}
      page++;
    } while(page<=total);
    // The product catalogue has no warehouse filter: scope it through the lot endpoint.
    if(warehouseId!=null) {
      Set<Long> present=new HashSet<>();
      for(int from=0;from<result.size();from+=100) {
        String ids=result.subList(from,Math.min(from+100,result.size())).stream().map(p -> p.id().toString()).collect(java.util.stream.Collectors.joining(","));
        fetchLots(List.of("produtos|"+ids),warehouseId).forEach(l -> present.add(l.produtoId()));
      }
      result.removeIf(p -> !present.contains(p.id()));
    }
    return result;
  }

  private JsonNode read(String text) {
    try {return json.readTree(text);}catch(Exception e){throw new IllegalStateException("Resposta inválida do iApp.",e);}
  }
  private int validate(JsonNode root,int page) {
    if(root==null || !root.path("success").asBoolean(false) || !root.path("response").isArray()
        || root.path("total").asInt(-1)<0)throw new IllegalStateException("Consulta ao iApp não concluída.");
    int total=root.path("total").asInt();
    if(root.get("response").isEmpty() && page<total)throw new IllegalStateException("Consulta incompleta do iApp.");
    return total;
  }
  private void positive(Long id) {if(id!=null && id<=0)throw new BussinesException("Identificador de depósito ou produto inválido.");}
  private String criterion(String text) {
    if(text==null || text.isBlank())return null;
    if(text.contains(";") || text.contains("|"))throw new BussinesException("A busca não pode conter os caracteres ; ou |.");
    return text.trim();
  }
  private String value(JsonNode node,String field) {return node.path(field).isNull() ? null : node.path(field).asText(null);}
}
