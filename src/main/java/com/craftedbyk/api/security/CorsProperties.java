package com.craftedbyk.api.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * CORS settings (PLAN.md sec 5.1). {@code credentialedOrigins} are the only origins allowed to send
 * cookies; {@code extraOrigins} (local profile only) are matched in addition to the regex.
 */
@ConfigurationProperties("app.cors")
public record CorsProperties(
    String allowedOriginRegex, List<String> credentialedOrigins, List<String> extraOrigins) {

  public CorsProperties {
    credentialedOrigins =
        credentialedOrigins == null ? List.of() : List.copyOf(credentialedOrigins);
    extraOrigins = extraOrigins == null ? List.of() : List.copyOf(extraOrigins);
  }
}
