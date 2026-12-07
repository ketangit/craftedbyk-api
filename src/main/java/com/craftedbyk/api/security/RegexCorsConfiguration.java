package com.craftedbyk.api.security;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.web.cors.CorsConfiguration;

/**
 * CORS configuration that matches origins with an exact regular expression (PLAN.md sec 5.1).
 * {@code allowedOriginPatterns} is wildcard-based and can't express "one optional subdomain label
 * of craftedbyk.com, https only", so {@link #checkOrigin} is overridden.
 */
public class RegexCorsConfiguration extends CorsConfiguration {

  private final Pattern originPattern;
  private final Set<String> extraOrigins;

  public RegexCorsConfiguration(
      Pattern originPattern, Set<String> extraOrigins, boolean allowCredentials) {
    this.originPattern = originPattern;
    this.extraOrigins = Set.copyOf(extraOrigins);
    setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    setAllowedHeaders(
        List.of("Content-Type", "X-Turnstile-Token", "X-XSRF-TOKEN", "Idempotency-Key"));
    setExposedHeaders(List.of("Content-Disposition"));
    setAllowCredentials(allowCredentials);
    setMaxAge(3600L);
  }

  @Override
  public String checkOrigin(String origin) {
    if (origin == null) {
      return null;
    }
    return originPattern.matcher(origin).matches() || extraOrigins.contains(origin) ? origin : null;
  }
}
