package com.astralis.flow.stockflow_api.model.dtos.reports;

import java.time.*;
import java.util.*;

public record OperationalReportResponse(LocalDate startDate,LocalDate endDate,String timeZone,Instant generatedAt,
    long completedProductionOrders,long separatedOrders,long separatedOrdersWithShortages,
    List<Day> daily,List<Picker> byPicker,History history) {
  public record Day(LocalDate date,long completedProductionOrders,long separatedOrders) {}
  public record Picker(UUID pickerId,String pickerName,long separatedOrders,long withShortages) {}
  public record History(long historicalProductionOrders,long historicalSeparatedOrders,long unattributedSeparatedOrders,
      long completedProductionsWithoutDate,long separatedOrdersWithoutDate) {}
}
