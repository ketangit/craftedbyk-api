package com.craftedbyk.api.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Deny by default, health only, and the API's response headers. */
class EndpointsTest extends ApiTestBase {

  @Test
  void healthIsOpenUnderApi() throws Exception {
    new TestBrowser(context)
        .origin(null)
        .perform(get("/api/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components").doesNotExist());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/actuator/env",
        "/api/actuator/info",
        "/api/actuator",
        "/actuator/health",
        "/api/admin",
        "/",
        "/index.html"
      })
  void everythingElseIsDenied(String path) throws Exception {
    new TestBrowser(context).origin(null).perform(get(path)).andExpect(status().isForbidden());
  }

  @Test
  void checkoutAndWebhookDoNotExistInMilestone1() throws Exception {
    TestBrowser browser = browser();
    browser.perform(post("/api/checkout/session")).andExpect(status().isForbidden());
    browser.perform(post("/api/webhooks/stripe")).andExpect(status().isForbidden());
  }

  @Test
  void securityHeadersAreSet() throws Exception {
    new TestBrowser(context)
        .perform(get("/api/products"))
        .andExpect(
            header()
                .string(
                    "Content-Security-Policy",
                    "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("X-Frame-Options", "DENY"))
        .andExpect(header().string("Referrer-Policy", "no-referrer"));
  }
}
