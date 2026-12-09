package com.craftedbyk.api.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CORS (PLAN.md sec 5.1): exact regex, credentials only for the apex. */
class CorsTest extends ApiTestBase {

  @ParameterizedTest
  @ValueSource(strings = {"https://craftedbyk.com"})
  void apexIsAllowedWithCredentials(String origin) throws Exception {
    new TestBrowser(context)
        .origin(origin)
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", origin))
        .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://layerframe.craftedbyk.com",
        "https://lineart.craftedbyk.com",
        "https://www.craftedbyk.com"
      })
  void subdomainsAreAllowedWithoutCredentials(String origin) throws Exception {
    new TestBrowser(context)
        .origin(origin)
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", origin))
        .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://craftedbyk.com",
        "https://evilcraftedbyk.com",
        "https://a.b.craftedbyk.com",
        "https://craftedbyk.com.evil.com",
        "https://craftedbyk.com:8443",
        "https://CRAFTEDBYK.com",
        "https://craftedbyk-prod.web.app",
        "http://localhost:3000",
        "null"
      })
  void otherOriginsAreRejected(String origin) throws Exception {
    new TestBrowser(context)
        .origin(origin)
        .perform(get("/api/products"))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/orders", "/api/puzzle/generate", "/api/cart/items"})
  void preflightIsAnsweredWithoutCsrfOrTurnstile(String path) throws Exception {
    new TestBrowser(context)
        .withoutTurnstile()
        .perform(
            options(path)
                .header("Access-Control-Request-Method", "POST")
                .header(
                    "Access-Control-Request-Headers",
                    "content-type,x-xsrf-token,x-turnstile-token"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", TestBrowser.APEX))
        .andExpect(header().string("Access-Control-Max-Age", "3600"));
  }
}
