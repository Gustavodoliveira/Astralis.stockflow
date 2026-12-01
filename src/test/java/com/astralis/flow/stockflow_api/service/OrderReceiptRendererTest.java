package com.astralis.flow.stockflow_api.service;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import java.nio.file.*;
import com.lowagie.text.pdf.*;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.astralis.flow.stockflow_api.model.entities.*;

class OrderReceiptRendererTest {
  @Test void eightyMillimeterReceiptWrapsLongContentAndIncludesEveryItemAndScan() throws Exception {
    var order=new ExternalOrder();order.setId(UUID.randomUUID());order.setNumeroPedido("123456");
    order.setNomeCliente("Cliente com um nome muito longo para testar a quebra de linha no cupom térmico");
    order.setStatusInterno("separado_com_pendencias");order.setItens(new ArrayList<>());
    var scans=new ArrayList<OrderLotScan>();
    for(int i=1;i<=35;i++) {
      var item=new ExternalOrderItem();item.setId(UUID.randomUUID());item.setProduto((long)i);item.setQtde(10);item.setUnidade("KG");
      item.setNomeProduto("ITEM"+i+" Erva com descrição extensa para testar a impressão sem cortes de conteúdo");
      item.setSeparationNote("Observação importante com acentuação. ".repeat(10)+"FIMNOTA"+i);
      var r=new OrderLotReservation();r.setId(UUID.randomUUID());r.setLote("LOTE"+i+"X".repeat(85));r.setQuantity(8);r.setSeparatedQuantity(6);
      r.setDataValidade("2027-12-01");r.setLocalizacao("Localização extensa " + "A".repeat(80));
      var scan=new OrderLotScan();scan.setExpectedLot(r.getLote());scan.setScannedLot(r.getLote());scan.setQuantity(6);
      scan.setScannedAt(Instant.parse("2026-12-01T18:00:00Z"));scan.setActorName("Gustavo Separador");scan.setProductName(item.getNomeProduto());
      r.setLastScan(scan);item.getReservas().add(r);order.getItens().add(item);scans.add(scan);
    }
    byte[] pdf=new OrderReceiptRenderer().render(order,"Gustavo Separador","Gustavo Separador",Instant.parse("2026-12-01T18:05:00Z"),scans);
    var reader=new PdfReader(pdf);
    try {
      assertThat(reader.getNumberOfPages()).isGreaterThan(1);
      var extractor=new PdfTextExtractor(reader);
      StringBuilder text=new StringBuilder();
      for(int page=1;page<=reader.getNumberOfPages();page++) {
        assertThat(reader.getPageSize(page).getWidth()).isCloseTo(OrderReceiptRenderer.WIDTH,within(.02f));
        text.append(extractor.getTextFromPage(page));
      }
      String content=text.toString().replaceAll("\\s+","");
      for(int i=1;i<=35;i++)assertThat(content).contains("ITEM"+i,"FIMNOTA"+i,"LOTE"+i+"X".repeat(85));
      assertThat(content).contains("01/12/202615:00:00","HISTORICODEBIPAGENS","Loteindicado:","Lotebipado:");
      Path path=Path.of("/tmp/stockflow-receipt-layout.pdf");Files.write(path,pdf);
    } finally {reader.close();}
  }
}
