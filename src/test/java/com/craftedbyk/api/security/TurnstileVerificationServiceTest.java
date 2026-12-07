package com.craftedbyk.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Turnstile siteverify checks (PLAN.md sec 5.3), against a mock server: no network. */
class TurnstileVerificationServiceTest {

  private static final String URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
  // Cloudflare's public test secret (always passes); never a real secret.
  private static final String TEST_SECRET = "1x0000000000000000000000000000000AA";

  private MockRestServiceServer server;

  private TurnstileVerificationService service(String secret, String action) {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    return new TurnstileVerificationService(
        builder.build(),
        new TurnstileProperties(secret, URL, "^craftedbyk\\.com$", action, Duration.ofSeconds(3)));
  }

  private void respond(String json) {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
  }

  @Test
  void validTokenForOurHostnamePasses() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    server
        .expect(requestTo(URL))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("response=tok")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("remoteip=203.0.113.9")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("idempotency_key=")))
        .andRespond(
            withSuccess(
                "{\"success\":true,\"hostname\":\"craftedbyk.com\",\"action\":\"order\"}",
                MediaType.APPLICATION_JSON));
    assertThat(s.verify("tok", "203.0.113.9")).isTrue();
    server.verify();
  }

  @Test
  void unsuccessfulVerificationFails() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    respond("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}");
    assertThat(s.verify("tok", null)).isFalse();
  }

  @Test
  void wrongHostnameFails() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    respond("{\"success\":true,\"hostname\":\"evilcraftedbyk.com\"}");
    assertThat(s.verify("tok", null)).isFalse();
  }

  @Test
  void wrongActionFailsWhenAnActionIsExpected() {
    TurnstileVerificationService s = service(TEST_SECRET, "order");
    respond("{\"success\":true,\"hostname\":\"craftedbyk.com\",\"action\":\"export\"}");
    assertThat(s.verify("tok", null)).isFalse();
  }

  @Test
  void timeoutFailsClosed() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("timeout")));
    assertThat(s.verify("tok", null)).isFalse();
  }

  @Test
  void serverErrorFailsClosed() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    server.expect(requestTo(URL)).andRespond(withServerError());
    assertThat(s.verify("tok", null)).isFalse();
  }

  @Test
  void missingSecretFailsWithoutCallingCloudflare() {
    TurnstileVerificationService s = service("", null);
    assertThat(s.verify("tok", null)).isFalse();
    server.verify(); // no request expected, none made
  }

  @Test
  void blankOrOversizedTokenFailsWithoutCallingCloudflare() {
    TurnstileVerificationService s = service(TEST_SECRET, null);
    assertThat(s.verify(" ", null)).isFalse();
    assertThat(s.verify("x".repeat(2049), null)).isFalse();
    server.verify();
  }

  @Test
  void propertiesNeverPrintTheSecret() {
    TurnstileProperties props =
        new TurnstileProperties(TEST_SECRET, URL, ".*", null, Duration.ofSeconds(3));
    assertThat(props.toString()).doesNotContain(TEST_SECRET).contains("<redacted>");
  }
}
