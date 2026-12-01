package com.astralis.flow.stockflow_api.service;

import java.util.*;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import lombok.RequiredArgsConstructor;

/** Commits the intent BEFORE HTTP. An uncertain response is never retried blindly. */
@Service @RequiredArgsConstructor
public class ProductionStockIntegrationService {
  private final ProductionStockStore store;
  private final ExternalApiClient client;
  private final ObjectMapper json;

  public List<ProductionStockStore.Operation> complete(UUID id,boolean moveErp) {
    var plan=store.prepare(id,moveErp);
    if(plan.stream().anyMatch(i->Set.of("SENDING","UNCERTAIN").contains(i.state())))
      throw new BussinesException("Há envio em andamento ou sem confirmação. Confira a movimentação no iApp antes de continuar.");
    for(var item:plan) {
      if(item.state().equals("SUCCEEDED"))continue;
      if(!store.claim(item.itemId()))throw new BussinesException("Produção já está sendo processada.");
      String response;
      try {
        response=client.post(item.endpoint(),json.readTree(item.payload()));
        var root=json.readTree(response);
        if(root==null || !root.path("success").isBoolean())throw new IllegalStateException("Resposta inválida");
        if(!root.path("success").asBoolean()) {
          // Explicit rejection has no confirmed effect, and can be retried with the same payload.
          store.result(item.itemId(),"PENDING",response);
          throw new Rejected();
        }
      } catch(Rejected e) {
        throw new BussinesException("iApp recusou o lançamento. Consulte o retorno da integração.");
      } catch(Exception e) {
        store.result(item.itemId(),"UNCERTAIN","Sem confirmação de resultado. Conferir no iApp.");
        throw new BussinesException("iApp não confirmou o lançamento. Reenvio bloqueado para evitar duplicidade.");
      }
      // A persistence failure leaves SENDING, also blocking automatic resubmission.
      store.result(item.itemId(),"SUCCEEDED",response);
    }
    store.finish(id);
    return store.operations(id);
  }
  private static class Rejected extends RuntimeException {}
}
