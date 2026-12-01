package com.astralis.flow.stockflow_api.service;

import java.io.ByteArrayOutputStream;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import com.astralis.flow.stockflow_api.model.entities.*;
import org.springframework.stereotype.Component;

@Component
public class OrderReceiptRenderer {
  public static final float WIDTH = 80f * 72f / 25.4f;
  private static final float MARGIN = 4f * 72f / 25.4f;
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
      .withZone(ZoneId.of("America/Sao_Paulo"));

  public byte[] render(ExternalOrder order, String picker, String submittedBy, Instant submittedAt, List<OrderLotScan> scans) {
    try (var out = new ByteArrayOutputStream()) {
      var doc = new Document(new Rectangle(WIDTH, 297f * 72f / 25.4f), MARGIN, MARGIN, 26, 24);
      var writer = PdfWriter.getInstance(doc,out);
      var base = font("DejaVuSans.ttf");
      var bold = font("DejaVuSans-Bold.ttf");
      writer.setPageEvent(new PdfPageEventHelper() {
        @Override public void onEndPage(PdfWriter w, Document d) {
          var cb = w.getDirectContent();
          cb.saveState(); cb.beginText(); cb.setCharacterSpacing(0); cb.setWordSpacing(0); cb.setHorizontalScaling(100); cb.setFontAndSize(base,7);
          cb.setTextMatrix(MARGIN,d.getPageSize().getHeight()-15); cb.showText("STOCKFLOW - CUPOM DE SEPARACAO");
          cb.setTextMatrix(MARGIN,11); cb.showText("Pagina " + w.getPageNumber() + " | Horarios: America/Sao_Paulo");
          cb.endText(); cb.restoreState();
        }
      });
      doc.open();
      line(doc,bold,11,"PEDIDO " + safe(order.getNumeroPedido()));
      line(doc,base,8,"Cliente: " + safe(order.getNomeCliente()));
      line(doc,base,8,"Separador: " + safe(picker));
      line(doc,base,8,"Enviado por: " + safe(submittedBy));
      line(doc,base,8,"Envio: " + DATE.format(submittedAt));
      line(doc,bold,9,"separado_com_pendencias".equals(order.getStatusInterno()) ? "SEPARADO COM PENDENCIAS" : "SEPARACAO CONCLUIDA");
      line(doc,base,8,"Conferencia e baixa de estoque no iApp.");
      int index=0;
      for(var item:order.getItens()) {
        if(writer.getVerticalPosition(true)<100)doc.newPage();
        rule(doc,base);
        line(doc,bold,9,(++index)+". " + safe(item.getNomeProduto() == null ? "Produto " + item.getProduto() : item.getNomeProduto()));
        line(doc,base,8,"Codigo: " + item.getProduto() + " | Unidade: " + safe(item.getUnidade()));
        int picked=item.getReservas().stream().mapToInt(OrderLotReservation::getSeparatedQuantity).sum();
        int reserved=item.getReservas().stream().mapToInt(OrderLotReservation::getQuantity).sum();
        line(doc,base,8,"Pedido: " + item.getQtde() + " | Reservado: " + reserved);
        line(doc,bold,9,"Separado: " + picked + " | Faltante: " + (item.getQtde()-picked));
        if(item.getReservas().isEmpty()) line(doc,bold,8,"SEM LOTE DISPONIVEL");
        for(var r:item.getReservas()) {
          line(doc,bold,8,"Lote indicado: " + r.getLote());
          line(doc,base,8,"Qtd. reservada: " + r.getQuantity() + " | Separada: " + r.getSeparatedQuantity());
          line(doc,base,8,"Validade: " + safe(r.getDataValidade()));
          line(doc,base,8,"Localizacao: " + safe(r.getLocalizacao()));
          if(r.getLastScan()!=null) {
            line(doc,bold,8,"Lote bipado: " + r.getLastScan().getScannedLot());
            line(doc,base,8,"Bipagem: " + DATE.format(r.getLastScan().getScannedAt()));
            line(doc,base,8,"Por: " + r.getLastScan().getActorName());
          } else line(doc,base,8,"Lote bipado: NAO REGISTRADO");
        }
        if(item.getSeparationNote()!=null && !item.getSeparationNote().isBlank())
          line(doc,base,8,"Observacao: " + item.getSeparationNote());
      }
      rule(doc,base);
      line(doc,bold,9,"HISTORICO DE BIPAGENS");
      if(scans.isEmpty()) line(doc,base,8,"Nenhuma bipagem registrada.");
      for(var scan:scans) {
        line(doc,bold,8,scan.getProductName());
        line(doc,base,8,"Indicado: " + scan.getExpectedLot());
        line(doc,base,8,"Bipado: " + scan.getScannedLot() + " | Qtd.: " + scan.getQuantity());
        line(doc,base,8,DATE.format(scan.getScannedAt()) + " | " + scan.getActorName());
      }
      rule(doc,base);
      line(doc,base,8,"Documento de separacao. Nao e documento fiscal.");
      doc.close(); return out.toByteArray();
    } catch(Exception e) { throw new IllegalStateException("Nao foi possivel gerar o cupom de separacao.",e); }
  }

  private BaseFont font(String name) throws Exception {
    try(var stream=getClass().getResourceAsStream("/fonts/"+name)) {
      if(stream==null)throw new IllegalStateException("Fonte do cupom não encontrada.");
      return BaseFont.createFont(name,BaseFont.IDENTITY_H,BaseFont.EMBEDDED,true,stream.readAllBytes(),null);
    }
  }

  private static String safe(String text) { return text == null || text.isBlank() ? "-" : text; }
  private void rule(Document doc, BaseFont font) throws DocumentException {
    line(doc,font,8,"------------------------------------------------");
  }
  private void line(Document doc,BaseFont font,float size,String text) throws DocumentException {
    // Explicit width-based wrapping also handles lot codes and names with no spaces.
    StringBuilder wrapped=new StringBuilder(), current=new StringBuilder();
    float available=WIDTH-2*MARGIN-1;
    for(char c:safe(text).replace('\r','\n').replace('\t',' ').toCharArray()) {
      if(c=='\n') {wrapped.append(current).append('\n');current.setLength(0);continue;}
      if(Character.isISOControl(c))continue;
      if(font.getWidthPoint(current.toString()+c,size)>available && !current.isEmpty()) {
        int split=current.lastIndexOf(" ");
        if(split>0) {wrapped.append(current.substring(0,split)).append('\n');current.delete(0,split+1);}
        else {wrapped.append(current).append('\n');current.setLength(0);}
      }
      current.append(c);
    }
    wrapped.append(current);
    var paragraph=new Paragraph(wrapped.toString(),new Font(font,size));
    paragraph.setLeading(size+2.5f); paragraph.setSpacingAfter(3);paragraph.setKeepTogether(false);
    doc.add(paragraph);
  }
}
