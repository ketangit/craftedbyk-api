package com.craftedbyk.api.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cloudflare Turnstile (PLAN.md sec 5.3). {@code secretKey} comes from env {@code
 * TURNSTILE_SECRET_KEY}; when it is empty every verification fails (fail closed).
 */
@ConfigurationProperties("app.turnstile")
public record TurnstileProperties(
    String secretKey,
    String verifyUrl,
    String expectedHostnameRegex,
    String expectedAction,
    Duration timeout) {

  @Override
  public String toString() {
    return "TurnstileProperties[secretKey=<redacted>, verifyUrl="
        + verifyUrl
        + ", expectedHostnameRegex="
        + expectedHostnameRegex
        + ", expectedAction="
        + expectedAction
        + ", timeout="
        + timeout
        + "]";
  }
}
