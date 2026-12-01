package com.astralis.flow.stockflow_api.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.astralis.flow.stockflow_api.client.ExternalApiClient;
import com.astralis.flow.stockflow_api.model.entities.InventoryCount;
import lombok.RequiredArgsConstructor;
import static com.astralis.flow.stockflow_api.model.entities.InventoryCount.State.*;

@Service @RequiredArgsConstructor
public class InventoryCountService {
  private final InventoryCountStore store;
  private final ExternalApiClient client;
  private final ObjectMapper json;

  public InventoryCount register(UUID id,String email) {
    var submission=store.prepare(id,email);
    if(submission.alreadyRegistered())return store.get(id);
    String response=null;
    InventoryCount.State state=UNCERTAIN;Long externalId=null;
    try {
      response=client.post("/apontamentos/estoques/lotes/cadastro",json.readerFor(java.util.LinkedHashMap.class).with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(submission.payload()));
      var root=json.readTree(response);
      if(root!=null && root.path("success").isBoolean()) {
        if(!root.path("success").asBoolean())state=REJECTED;
        else {
          var node=root.path("response");long result=(node.isObject()?node.path("id"):node).asLong(-1);
          if(result>0) {state=REGISTERED;externalId=result;}
        }
      }
    } catch(Exception ignored) { /* The remote effect may exist: never post again automatically. */ }
    return store.result(id,state,externalId,response);
  }
}
