package com.astralis.flow.stockflow_api.controller;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import com.astralis.flow.stockflow_api.model.dtos.inventory.*;
import com.astralis.flow.stockflow_api.service.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;

@RestController @RequestMapping("/inventory") @RequiredArgsConstructor
public class InventoryCountController {
  private final InventoryCountStore store;
  private final InventoryCountService service;
  private final InventoryLotGateway lots;
  public record History(List<InventoryCountResponse> content,int page,int totalPages,long totalElements) {}
  public record Lookup(boolean found,InventoryLotGateway.Lot lot) {}
  public record ReconcileRequest(@NotNull Boolean applied,@Positive Long externalLotId,@NotBlank @Size(max=1000) String evidence) {}

  @GetMapping("/lot")
  public Lookup lookup(@RequestParam Long productId,@RequestParam String lot,@RequestParam Long warehouseId) {
    var match=lots.find(productId,lot,warehouseId);return new Lookup(match.isPresent(),match.orElse(null));
  }
  @PostMapping("/counts")
  public InventoryCountResponse save(@RequestBody @Valid SaveInventoryCountRequest request,java.security.Principal actor) {
    return InventoryCountResponse.of(store.save(request,actor.getName()));
  }
  @GetMapping("/counts")
  public History history(@RequestParam(defaultValue="0") int page) {
    var result=store.list(page);
    return new History(result.getContent().stream().map(InventoryCountResponse::of).toList(),page,result.getTotalPages(),result.getTotalElements());
  }
  @GetMapping("/counts/{id}")
  public InventoryCountResponse get(@PathVariable UUID id) {return InventoryCountResponse.of(store.get(id));}
  @PostMapping("/counts/{id}/register")
  public InventoryCountResponse register(@PathVariable UUID id,java.security.Principal actor) {
    return InventoryCountResponse.of(service.register(id,actor.getName()));
  }
  @PostMapping("/counts/{id}/reconcile")
  public InventoryCountResponse reconcile(@PathVariable UUID id,@RequestBody @Valid ReconcileRequest request,java.security.Principal actor) {
    return InventoryCountResponse.of(store.reconcile(id,request.applied(),request.externalLotId(),request.evidence(),actor.getName()));
  }
}
