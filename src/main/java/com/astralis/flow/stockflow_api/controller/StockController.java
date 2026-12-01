package com.astralis.flow.stockflow_api.controller;

import com.astralis.flow.stockflow_api.config.ExternalApiConfig;
import com.astralis.flow.stockflow_api.model.dtos.external.client.ClientResponseDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.products.ProductResponseDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteResponseDto;
import com.astralis.flow.stockflow_api.model.dtos.external.lot.LoteWithProductResponseDto;
import com.astralis.flow.stockflow_api.service.StockIntegrationService;

import io.swagger.v3.oas.annotations.Operation;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/stock")
public class StockController {
  private final StockIntegrationService stockIntegrationService;
  private final ExternalApiConfig externalApiConfig;
  private final com.astralis.flow.stockflow_api.service.StockQueryService queries;

  @Autowired
  public StockController(
      StockIntegrationService stockIntegrationService,
      ExternalApiConfig externalApiConfig,
      com.astralis.flow.stockflow_api.service.StockQueryService queries) {
    this.stockIntegrationService = stockIntegrationService;
    this.externalApiConfig = externalApiConfig;
    this.queries = queries;
  }

  @GetMapping("/depositos")
  public List<com.astralis.flow.stockflow_api.service.StockQueryService.Warehouse> warehouses() {
    return queries.warehouses();
  }

  @GetMapping("/lotes")
  public List<LoteWithProductResponseDto> lots(@RequestParam(required=false) String identificacao,
      @RequestParam(required=false) String localizacao,@RequestParam(required=false) Long produtoId,
      @RequestParam(required=false) Long depositoId) {
    return queries.describedLots(identificacao,localizacao,produtoId,depositoId);
  }

  @GetMapping("/produtos")
  public List<ProductResponseDTO> products(@RequestParam String descricao,@RequestParam(required=false) Long depositoId) {
    return queries.products("descricao",descricao,depositoId);
  }

  @GetMapping("/getLotByLocation/{location}")
  @Operation(summary = "Buscar lotes por localização")
  public ResponseEntity<List<LoteWithProductResponseDto>> getLotByLocation(@PathVariable String location,
      @RequestParam(required=false) Long depositoId) {
    return ResponseEntity.ok(queries.describedLots(null,location,null,depositoId));
  }

  @GetMapping("/getLotById/{Id}")
  @Operation(summary = "Buscar lote por ID do lote")
  public ResponseEntity<List<LoteResponseDto>> getLotById(@PathVariable Long Id) {
    return ResponseEntity.ok(queries.lotById(Id));
  }

  @GetMapping("/getLotesByProductId/{id}")
  @Operation(summary = "Buscar lotes por ID do produto")
  public ResponseEntity<List<LoteResponseDto>> getLotesByProductId(@PathVariable Long id,
      @RequestParam(required=false) Long depositoId) {
    return ResponseEntity.ok(queries.lots(null,null,id,depositoId));
  }

  @GetMapping("/getItemByDescription/{description}")
  @Operation(summary = "Buscar produtos por descrição")
  public ResponseEntity<List<ProductResponseDTO>> getItemByDescription(@PathVariable String description,
      @RequestParam(required=false) Long depositoId) {
    return ResponseEntity.ok(queries.products("descricao",description,depositoId));
  }

  @GetMapping("/getItemByCod/{cod}")
  @Operation(summary = "Buscar produtos por código")
  public ResponseEntity<List<ProductResponseDTO>> getItemByCod(@PathVariable String cod,
      @RequestParam(required=false) Long depositoId) {
    return ResponseEntity.ok(queries.products("identificacao",cod,depositoId));
  }

  @GetMapping("/getItemById/{id}")
  @Operation(summary = "Buscar produtos por ID")
  public ResponseEntity<List<ProductResponseDTO>> getItemById(@PathVariable String id) {
    try {
      List<ProductResponseDTO> products = stockIntegrationService.getProductsById(id);
      return ResponseEntity.ok(products);
    } catch (Exception e) {
      return ResponseEntity.internalServerError().build();
    }
  }

  @GetMapping("/getClientById/{id}")
  @Operation(summary = "Buscar cliente por ID")
  public ResponseEntity<List<ClientResponseDTO>> getClientById(@PathVariable String id) {
    try {
      List<ClientResponseDTO> clients = stockIntegrationService.getClientById(id);
      return ResponseEntity.ok(clients);
    } catch (Exception e) {
      return ResponseEntity.internalServerError().build();
    }
  }

  @GetMapping("/debug/config")
  @Operation(summary = "Debug: Verificar configuração da API externa")
  public ResponseEntity<Map<String, Object>> debugConfiguration() {
    Map<String, Object> config = new HashMap<>();
    config.put("baseUrl", externalApiConfig.getBaseUrl());
    config.put("tokenConfigured", !externalApiConfig.getToken().equals("DEFAULT_TOKEN"));
    config.put("secretConfigured", !externalApiConfig.getSecret().equals("DEFAULT_SECRET"));
    config.put("tokenLength", externalApiConfig.getToken().length());
    config.put("secretLength", externalApiConfig.getSecret().length());

    // Log no console também
    externalApiConfig.logConfiguration();

    return ResponseEntity.ok(config);
  }

  @GetMapping("/debug/env")
  @Operation(summary = "Debug: Verificar variáveis de ambiente")
  public ResponseEntity<Map<String, Object>> debugEnvironment() {
    Map<String, Object> env = new HashMap<>();
    env.put("EXTERNAL_API_TOKEN_env", System.getenv("EXTERNAL_API_TOKEN"));
    env.put("EXTERNAL_API_SECRET_env", System.getenv("EXTERNAL_API_SECRET"));
    env.put("EXTERNAL_API_BASE_URL_env", System.getenv("EXTERNAL_API_BASE_URL"));

    env.put("tokenFromConfig", externalApiConfig.getToken());
    env.put("secretFromConfig", externalApiConfig.getSecret());
    env.put("baseUrlFromConfig", externalApiConfig.getBaseUrl());

    // Verificar tamanhos
    env.put("tokenEnvLength",
        System.getenv("EXTERNAL_API_TOKEN") != null ? System.getenv("EXTERNAL_API_TOKEN").length() : "null");
    env.put("secretEnvLength",
        System.getenv("EXTERNAL_API_SECRET") != null ? System.getenv("EXTERNAL_API_SECRET").length() : "null");

    return ResponseEntity.ok(env);
  }
}