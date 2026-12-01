package com.astralis.flow.stockflow_api.service;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import lombok.RequiredArgsConstructor;

/** All production edits and stock preparation share the sales reservation mutex. */
@Service @RequiredArgsConstructor
public class ProductionStockGuard {
  private final JdbcTemplate jdbc;
  public void lock() {
    jdbc.queryForObject("select id from order_reservation_lock where id=1 for update",Long.class);
  }
  public void editable(UUID id) {
    lock();
    if(Boolean.TRUE.equals(jdbc.queryForObject(
        "select count(*)>0 from production_stock_operation where order_id=?",Boolean.class,id)))
      throw new BussinesException("A produção já iniciou movimentações no iApp e não pode ser alterada ou excluída.");
  }
  public long reserved(Long lotId) {
    return lotId==null?0:reservedByLots(java.util.List.of(lotId)).getOrDefault(lotId,0L);
  }
  public java.util.Map<Long,Long> reservedByLots(java.util.Collection<Long> lotIds) {
    var ids=lotIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
    java.util.Map<Long,Long> result=new java.util.HashMap<>();
    for(int start=0;start<ids.size();start+=500) {
      var batch=ids.subList(start,Math.min(start+500,ids.size()));
      String placeholders=String.join(",",java.util.Collections.nCopies(batch.size(),"?"));
      jdbc.query("select lot_id,sum(quantity) quantity from production_stock_operation where item_type='Input' and state <> 'SUCCEEDED' and lot_id in ("+placeholders+") group by lot_id",
          (org.springframework.jdbc.core.RowCallbackHandler) r->result.put(r.getLong("lot_id"),r.getBigDecimal("quantity").setScale(0,java.math.RoundingMode.CEILING).longValueExact()),batch.toArray());
    }
    return result;
  }
}
