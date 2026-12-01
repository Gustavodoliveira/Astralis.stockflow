package com.astralis.flow.stockflow_api.model.mappers;

import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.astralis.flow.stockflow_api.model.dtos.external.orders.ExternalOrderDTO;
import com.astralis.flow.stockflow_api.model.entities.ExternalOrder;
import com.astralis.flow.stockflow_api.model.entities.ExternalOrderItem;

@Component
public class ExternalOrderMapper {

  public ExternalOrder toEntity(ExternalOrderDTO dto) {
    ExternalOrder order = new ExternalOrder();
    order.setExternalId(dto.id());
    order.setNumeroPedido(dto.numeroPedido());
    order.setCliente(dto.cliente());
    order.setStatus(dto.status());
    order.setXped(dto.xped());

    if (dto.volumes() != null) {
      order.setEspecieVolumes(dto.volumes().especieVolumes());
      order.setQtdeVolumes(dto.volumes().qtdeVolumes());
    }

    if (dto.datas() != null) {
      order.setDataPrevisao(dto.datas().dataPrevisao());
      order.setDataCriacao(dto.datas().dataCriacao());
      order.setDataUltimaAtualizacao(dto.datas().dataUltimaAtualizacao());
    }

    if (dto.valores() != null) {
      order.setValorFrete(dto.valores().valorFrete());
      order.setValorTotal(dto.valores().valorTotal());
    }

    if (dto.produtos() != null) {
      List<ExternalOrderItem> itens = dto.produtos().stream()
          .map(p -> toItemEntity(p, order))
          .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
      order.setItens(itens);
    }

    return order;
  }

  /** Update the managed order without replacing local assignment, progress or item identities. */
  public void updateEntity(ExternalOrder order, ExternalOrderDTO dto) {
    ExternalOrder incoming = toEntity(dto);
    order.setNumeroPedido(incoming.getNumeroPedido());
    order.setCliente(incoming.getCliente());
    order.setStatus(incoming.getStatus());
    order.setXped(incoming.getXped());
    order.setEspecieVolumes(incoming.getEspecieVolumes());
    order.setQtdeVolumes(incoming.getQtdeVolumes());
    order.setDataPrevisao(incoming.getDataPrevisao());
    order.setDataCriacao(incoming.getDataCriacao());
    order.setDataUltimaAtualizacao(incoming.getDataUltimaAtualizacao());
    order.setValorFrete(incoming.getValorFrete());
    order.setValorTotal(incoming.getValorTotal());
    if (order.getItens() == null) order.setItens(new ArrayList<>());
    Map<Long, ExternalOrderItem> existing = new HashMap<>();
    order.getItens().forEach(item -> existing.put(item.getExternalItemId(), item));
    List<ExternalOrderItem> merged = new ArrayList<>();
    if (incoming.getItens() != null) for (ExternalOrderItem fresh : incoming.getItens()) {
      ExternalOrderItem item = existing.get(fresh.getExternalItemId());
      if (item == null) {
        fresh.setExternalOrder(order);
        merged.add(fresh);
        continue;
      }
      boolean sameProduct = Objects.equals(item.getProduto(), fresh.getProduto());
      item.setProduto(fresh.getProduto());
      item.setQtde(fresh.getQtde());
      item.setValorUnitario(fresh.getValorUnitario());
      item.setDadosAdicionais(fresh.getDadosAdicionais());
      item.setObsItem(fresh.getObsItem());
      item.setPesoBruto(fresh.getPesoBruto());
      item.setPesoLiquido(fresh.getPesoLiquido());
      if (order.getUserId() == null || !sameProduct) {
        item.setUnidade(fresh.getUnidade());
        item.setLote(fresh.getLote());
        item.setDataValidade(fresh.getDataValidade());
        item.setLocalizacao(null);
        item.setNomeProduto(null);
        item.setTipoProduto(null);
      }
      merged.add(item);
    }
    order.getItens().removeIf(item -> !merged.contains(item));
    for (ExternalOrderItem item : merged) if (!order.getItens().contains(item)) order.getItens().add(item);
  }

  private ExternalOrderItem toItemEntity(ExternalOrderDTO.Produto dto, ExternalOrder order) {
    ExternalOrderItem item = new ExternalOrderItem();
    item.setExternalOrder(order);
    item.setExternalItemId(dto.id());
    item.setProduto(dto.produto());
    item.setQtde(dto.qtde());
    item.setValorUnitario(dto.valorUnitario());
    item.setDadosAdicionais(dto.dadosAdicionais());
    item.setObsItem(dto.obsItem());
    item.setPesoBruto(dto.pesoBruto());
    item.setPesoLiquido(dto.pesoLiquido());
    item.setUnidade(dto.unidade());
    item.setLote(dto.lote());
    item.setDataValidade(dto.dataValidade());
    return item;
  }
}
