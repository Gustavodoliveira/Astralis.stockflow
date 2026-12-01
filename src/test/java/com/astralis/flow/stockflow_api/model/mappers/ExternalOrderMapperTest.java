package com.astralis.flow.stockflow_api.model.mappers;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO;
import com.astralis.flow.stockflow_api.model.entities.*;

class ExternalOrderMapperTest {
  @Test void repeatedSyncKeepsAssignmentProgressAndItemLotWhileUpdatingQuantity() {
    var order = new ExternalOrder();
    var user = UUID.randomUUID();
    order.setUserId(user);
    order.setStatusInterno("separacao");
    var item = new ExternalOrderItem();
    item.setId(UUID.randomUUID());
    item.setExternalItemId(5L);
    item.setProduto(10L);
    item.setLote("SEPARADO");
    item.setLocalizacao("A1");
    order.setItens(new ArrayList<>(List.of(item)));
    var product = new ExternalOrderDTO.Produto(5L,10L,7,BigDecimal.TEN,null,null,null,null,"KG",null,null);
    var incoming = new ExternalOrderDTO(1L,"123",1L,"stock",null,null,null,null,List.of(product));
    var mapper = new ExternalOrderMapper();
    mapper.updateEntity(order,incoming);
    mapper.updateEntity(order,incoming);
    assertThat(order.getUserId()).isEqualTo(user);
    assertThat(order.getStatusInterno()).isEqualTo("separacao");
    assertThat(order.getItens()).containsExactly(item);
    assertThat(item.getQtde()).isEqualTo(7);
    assertThat(item.getLote()).isEqualTo("SEPARADO");
    assertThat(item.getLocalizacao()).isEqualTo("A1");
  }
}
