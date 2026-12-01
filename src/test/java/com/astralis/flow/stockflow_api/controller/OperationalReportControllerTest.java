package com.astralis.flow.stockflow_api.controller;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.astralis.flow.stockflow_api.config.FilterSecurity;
import com.astralis.flow.stockflow_api.repository.UserRepository;
import com.astralis.flow.stockflow_api.service.*;
import com.astralis.flow.stockflow_api.model.dtos.reports.OperationalReportResponse;

@WebMvcTest(OperationalReportController.class) @Import(FilterSecurity.class)
class OperationalReportControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean OperationalReportService reports;
  @MockitoBean UserRepository users;
  @MockitoBean JwtService jwt;
  @Test @WithMockUser(roles="ADMIN") void adminCanReadTotalsByPeriod() throws Exception {
    var day=LocalDate.of(2026,12,1);
    when(reports.report(day,day)).thenReturn(new OperationalReportResponse(day,day,"America/Sao_Paulo",Instant.now(),3,8,1,List.of(),List.of(),new OperationalReportResponse.History(0,0,0,0,0)));
    mvc.perform(get("/reports/operations").param("startDate","2026-12-01").param("endDate","2026-12-01")).andExpect(status().isOk()).andExpect(jsonPath("$.completedProductionOrders").value(3)).andExpect(jsonPath("$.separatedOrders").value(8));
  }
  @Test @WithMockUser(roles="SUPERVISOR") void supervisorCanReadReports() throws Exception {
    mvc.perform(get("/reports/operations").param("startDate","2026-12-01").param("endDate","2026-12-01")).andExpect(status().isOk());
    verify(reports).report(LocalDate.of(2026,12,1),LocalDate.of(2026,12,1));
  }
  @Test @WithMockUser(roles="PICKER") void pickerCannotReadTeamProductivity() throws Exception {
    mvc.perform(get("/reports/operations").param("startDate","2026-12-01").param("endDate","2026-12-01")).andExpect(status().isForbidden());verifyNoInteractions(reports);
  }
  @Test @WithMockUser(roles="PRODUCTION") void productionCannotReadTeamProductivity() throws Exception {
    mvc.perform(get("/reports/operations").param("startDate","2026-12-01").param("endDate","2026-12-01")).andExpect(status().isForbidden());verifyNoInteractions(reports);
  }
  @Test @WithMockUser(roles="ADMIN") void malformedOrMissingDateIsBadRequest() throws Exception {
    mvc.perform(get("/reports/operations").param("startDate","01/12/2026").param("endDate","2026-12-01")).andExpect(status().isBadRequest());
    mvc.perform(get("/reports/operations")).andExpect(status().isBadRequest());verifyNoInteractions(reports);
  }
}
