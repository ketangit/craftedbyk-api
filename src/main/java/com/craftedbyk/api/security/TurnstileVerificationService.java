package com.craftedbyk.api.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Verifies a Turnstile token with Cloudflare's {@code siteverify} (PLAN.md sec 5.3). Checks {@code
 * success}, {@code hostname} and, if configured, {@code action}. Any error or timeout fails closed.
 * Never logs the token or the secret.
 */
@Service
public class TurnstileVerificationService {

  private static final Logger log = LoggerFactory.getLogger(TurnstileVerificationService.class);

  private final RestClient client;
  private final TurnstileProperties props;
  private final Pattern hostnamePattern;

  /**
   * @param client a {@link RestClient} with connect and read timeouts (see {@code SecurityConfig});
   *     tests pass one bound to a mock server
   */
  public TurnstileVerificationService(
      @Qualifier("turnstileRestClient") RestClient client, TurnstileProperties props) {
    this.client = client;
    this.props = props;
    this.hostnamePattern = Pattern.compile(props.expectedHostnameRegex());
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record SiteverifyResponse(boolean success, String hostname, String action) {}

  public boolean verify(String token, String remoteIp) {
    if (props.secretKey() == null || props.secretKey().isBlank()) {
      log.warn("Turnstile secret is not configured; rejecting (fail closed)");
      return false;
    }
    if (token == null || token.isBlank() || token.length() > 2048) {
      return false;
    }
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("secret", props.secretKey());
    form.add("response", token);
    if (remoteIp != null) {
      form.add("remoteip", remoteIp);
    }
    form.add("idempotency_key", UUID.randomUUID().toString());
    try {
      SiteverifyResponse result =
          client
              .post()
              .uri(props.verifyUrl())
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .body(form)
              .retrieve()
              .body(SiteverifyResponse.class);
      if (result == null || !result.success()) {
        return false;
      }
      if (result.hostname() == null || !hostnamePattern.matcher(result.hostname()).matches()) {
        return false;
      }
      String expectedAction = props.expectedAction();
      return expectedAction == null
          || expectedAction.isBlank()
          || expectedAction.equals(result.action());
    } catch (RuntimeException e) {
      log.warn("Turnstile verification failed ({}); rejecting", e.getClass().getSimpleName());
      return false;
    }
  }
}
