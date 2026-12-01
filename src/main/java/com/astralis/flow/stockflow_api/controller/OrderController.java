package com.astralis.flow.stockflow_api.controller;

import java.util.List;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestParam;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.OrderSyncResponse;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.astralis.flow.stockflow_api.model.dtos.external.orders.AssignSeparadorRequestDTO;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderResponseDTO;
import com.astralis.flow.stockflow_api.service.OrderIntegrationService;

import lombok.AllArgsConstructor;

@RestController
@RequestMapping("/orders")
@AllArgsConstructor
public class OrderController {
  private final OrderIntegrationService orderIntegrationService;
  private final com.astralis.flow.stockflow_api.service.OrderSeparationService separationService;
  private final com.astralis.flow.stockflow_api.service.OrderReceiptService receiptService;

  @PostMapping("/{id}/bipagens")
  public com.astralis.flow.stockflow_api.model.entities.OrderLotScan scan(@PathVariable UUID id,
      @jakarta.validation.Valid @RequestBody com.astralis.flow.stockflow_api.model.dtos.external.orders.ScanOrderLotRequest request,
      org.springframework.security.core.Authentication authentication) {
    boolean admin=authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    return separationService.scan(id,request,authentication.getName(),admin);
  }

  @GetMapping(value="/{id}/cupom", produces="application/pdf")
  public ResponseEntity<byte[]> receipt(@PathVariable UUID id) {
    byte[] pdf=receiptService.latest(id);
    return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_PDF)
        .header("Content-Disposition","attachment; filename=\"cupom-separacao-"+id+".pdf\"")
        .header("Cache-Control","no-store").contentLength(pdf.length).body(pdf);
  }

  @PostMapping("/{id}/itens/{itemId}/buscar-lotes")
  public ExternalOrderResponseDTO refreshProduct(@PathVariable UUID id,@PathVariable UUID itemId,
      org.springframework.security.core.Authentication authentication) {
    boolean admin=authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    return orderIntegrationService.refreshProduct(id,itemId,authentication.getName(),admin);
  }

  @PostMapping("/{id}/faturado")
  public ExternalOrderResponseDTO markBilled(@PathVariable UUID id,
      org.springframework.security.core.Authentication authentication) {
    return orderIntegrationService.markBilled(id,authentication.getName());
  }

  public record CancelRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=500) String reason) {}

  @PostMapping("/{id}/cancelar")
  public ExternalOrderResponseDTO cancel(@PathVariable UUID id,@jakarta.validation.Valid @RequestBody CancelRequest request,
      org.springframework.security.core.Authentication authentication) {
    boolean admin=authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    return orderIntegrationService.cancelOrder(id,request.reason(),authentication.getName(),admin);
  }

  @GetMapping("/separados")
  public List<ExternalOrderResponseDTO> listSeparated() {
    return orderIntegrationService.listSeparated();
  }

  @PatchMapping("/{id}/separacao")
  public ExternalOrderResponseDTO saveSeparation(@PathVariable UUID id,
      @jakarta.validation.Valid @RequestBody com.astralis.flow.stockflow_api.model.dtos.external.orders.SaveOrderSeparationRequest request,
      org.springframework.security.core.Authentication authentication) {
    boolean admin = authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    return orderIntegrationService.saveSeparation(id, request, authentication.getName(), admin);
  }

  @GetMapping("/{id}")
  public ResponseEntity<ExternalOrderResponseDTO> getOrderById(@PathVariable UUID id) {
    return ResponseEntity.ok(orderIntegrationService.getOrderById(id));
  }

  @PostMapping("/sync")
  public ResponseEntity<OrderSyncResponse> syncOrders(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
    return ResponseEntity.ok(orderIntegrationService.synchronize(startDate, endDate));
  }

  @GetMapping
  public List<ExternalOrderResponseDTO> listOrders(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
    return orderIntegrationService.listOrders(startDate, endDate);
  }

  @GetMapping("/sync/raw")
  public ResponseEntity<String> syncOrdersRaw() {
    return ResponseEntity.ok(orderIntegrationService.getRawSyncOrders());
  }

  @org.springframework.web.bind.annotation.DeleteMapping("/{id}/separador")
  public ResponseEntity<Void> unassignSeparador(@PathVariable UUID id) {
    orderIntegrationService.unassignSeparador(id);
    return ResponseEntity.noContent().build();
  }

  @PatchMapping("/{id}/separador")
  public ResponseEntity<ExternalOrderResponseDTO> assignSeparador(
      @PathVariable UUID id,
      @RequestBody AssignSeparadorRequestDTO request) {
    return ResponseEntity.ok(orderIntegrationService.assignSeparador(id, request.userId()));
  }
}
