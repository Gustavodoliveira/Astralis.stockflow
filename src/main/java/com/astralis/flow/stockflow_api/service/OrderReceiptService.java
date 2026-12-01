package com.astralis.flow.stockflow_api.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.astralis.flow.stockflow_api.model.entities.*;
import com.astralis.flow.stockflow_api.repository.*;
import com.astralis.flow.stockflow_api.exception.BussinesException;
import lombok.RequiredArgsConstructor;

@Service @RequiredArgsConstructor
public class OrderReceiptService {
  private final OrderSeparationReceiptRepository receipts;
  private final OrderLotScanRepository scans;
  private final UserRepository users;
  private final OrderReceiptRenderer renderer;

  @Transactional
  public void create(ExternalOrder order, User actor) {
    var now=Instant.now();
    String picker=users.findById(order.getUserId()).map(User::getName).orElse("Nao informado");
    var receipt=new OrderSeparationReceipt();receipt.setOrderId(order.getId());receipt.setCreatedAt(now);
    receipt.setPdfContent(renderer.render(order,picker,actor.getName(),now,
        scans.findByOrderIdOrderByScannedAtAscIdAsc(order.getId())));
    receipts.save(receipt);
  }

  @Transactional(readOnly=true)
  public byte[] latest(UUID orderId) {
    return receipts.findFirstByOrderIdOrderByCreatedAtDescIdDesc(orderId)
        .orElseThrow(() -> new BussinesException("O cupom sera gerado ao concluir a separacao."))
        .getPdfContent();
  }
}
