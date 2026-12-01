package com.astralis.flow.stockflow_api.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.astralis.flow.stockflow_api.config.*;
import com.astralis.flow.stockflow_api.repository.UserRepository;
import com.astralis.flow.stockflow_api.service.*;

@WebMvcTest(OperationalReportController.class) @Import({FilterSecurity.class,WebCorsConfiguration.class})
class WebCorsControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean OperationalReportService reports;
  @MockitoBean UserRepository users;
  @MockitoBean JwtService jwt;
  @Test void browserPreflightAcceptsConfiguredOriginAndAuthorizationHeader() throws Exception {
    mvc.perform(options("/reports/operations").header("Origin","http://localhost:4173")
      .header("Access-Control-Request-Method","GET").header("Access-Control-Request-Headers","authorization,content-type"))
      .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","http://localhost:4173"));
  }
  @Test void unknownOriginIsNotGrantedAccess() throws Exception {
    mvc.perform(options("/reports/operations").header("Origin","https://unknown.example")
      .header("Access-Control-Request-Method","GET"))
      .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }
  @Test @org.springframework.security.test.context.support.WithMockUser(roles="ADMIN")
  void pdfDownloadHeadersAreExposedWithoutCookieCredentials() throws Exception {
    mvc.perform(get("/reports/operations").param("startDate","2026-12-01").param("endDate","2026-12-01").header("Origin","http://localhost:4173"))
      .andExpect(status().isOk()).andExpect(header().string("Access-Control-Expose-Headers","Content-Disposition"))
      .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
  }
}
