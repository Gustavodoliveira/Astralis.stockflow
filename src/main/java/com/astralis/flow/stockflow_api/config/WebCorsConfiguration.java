package com.astralis.flow.stockflow_api.config;

import java.net.URI;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.web.cors.*;

@Configuration
public class WebCorsConfiguration {
  @Value("${APP_CORS_ALLOWED_ORIGINS:http://localhost:8081,http://localhost:4173}")
  private String configuredOrigins;

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    List<String> origins=Arrays.stream(configuredOrigins.split(",")).map(String::trim).filter(s->!s.isEmpty()).map(s->{
      String origin=s.replaceAll("/+$","");URI uri=URI.create(origin);
      if(!Set.of("http","https").contains(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null
          || (uri.getPath()!=null && !uri.getPath().isEmpty()) || uri.getQuery()!=null || uri.getFragment()!=null)
        throw new IllegalArgumentException("APP_CORS_ALLOWED_ORIGINS deve conter origens HTTP/HTTPS completas, separadas por vírgula, sem caminhos ou curingas.");
      return origin;
    }).toList();
    var config=new CorsConfiguration();config.setAllowedOrigins(origins);
    config.setAllowedMethods(List.of("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
    config.setAllowedHeaders(List.of("Authorization","Content-Type","Accept","X-Requested-With","Cache-Control","Pragma"));
    config.setExposedHeaders(List.of("Content-Disposition"));config.setAllowCredentials(false);config.setMaxAge(3600L);
    var source=new UrlBasedCorsConfigurationSource();source.registerCorsConfiguration("/**",config);return source;
  }
}
