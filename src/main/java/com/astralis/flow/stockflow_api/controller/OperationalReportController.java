package com.astralis.flow.stockflow_api.controller;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import com.astralis.flow.stockflow_api.model.dtos.reports.OperationalReportResponse;
import com.astralis.flow.stockflow_api.service.OperationalReportService;
import lombok.RequiredArgsConstructor;

@RestController @RequestMapping("/reports") @RequiredArgsConstructor
public class OperationalReportController {
  private final OperationalReportService reports;
  @GetMapping("/operations")
  public OperationalReportResponse operations(
      @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate startDate,
      @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate endDate) {
    return reports.report(startDate,endDate);
  }
  @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
      org.springframework.web.bind.MissingServletRequestParameterException.class})
  public org.springframework.http.ResponseEntity<?> invalidDate(Exception ex) {
    return org.springframework.http.ResponseEntity.badRequest().body(java.util.Map.of("message","Informe as datas inicial e final no formato AAAA-MM-DD."));
  }
}
