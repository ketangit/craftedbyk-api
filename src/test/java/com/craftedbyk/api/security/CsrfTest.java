package com.craftedbyk.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** CSRF double-submit (PLAN.md sec 5.2, 5.6). */
class CsrfTest extends ApiTestBase {

  private static final String ADD_PRODUCT = "{\"productId\":1,\"quantity\":1}";

  @Test
  void sessionEndpointIssuesOnlyTheCsrfCookie() throws Exception {
    List<String> setCookies =
        new TestBrowser(context)
            .perform(get("/api/session"))
            .andExpect(status().isNoContent())
            .andExpect(header().string("Cache-Control", "private, no-store"))
            .andReturn()
            .getResponse()
            .getHeaders("Set-Cookie");
    assertThat(setCookies).hasSize(1);
    String cookie = setCookies.getFirst();
    assertThat(cookie).startsWith(TestBrowser.XSRF + "=");
    // SameSite=Strict is asserted against a real container in RealServerCookieTest (MockMvc drops
    // that attribute when rendering a servlet Cookie).
    assertThat(cookie).contains("Secure", "Path=/");
    assertThat(cookie).doesNotContain("HttpOnly", "Domain=");
  }

  @Test
  void writeWithoutCsrfTokenIsRejected() throws Exception {
    new TestBrowser(context)
        .perform(
            put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(ADD_PRODUCT))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("csrf"))
        .andExpect(
            header()
                .stringValues(
                    "Set-Cookie",
                    org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.not(
                            org.hamcrest.Matchers.startsWith(TestBrowser.SESSION)))));
  }

  @Test
  void cookieWithoutMatchingHeaderIsRejected() throws Exception {
    new TestBrowser(context)
        .fetchCsrf()
        .withoutCsrfHeader()
        .perform(
            put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(ADD_PRODUCT))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("csrf"));
  }

  @Test
  void mismatchedTokenIsRejected() throws Exception {
    TestBrowser browser = new TestBrowser(context).fetchCsrf().withoutCsrfHeader();
    browser
        .perform(
            delete("/api/cart").header("X-XSRF-TOKEN", "not-" + browser.cookie(TestBrowser.XSRF)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("csrf"));
  }

  @Test
  void matchingTokenIsAccepted() throws Exception {
    browser()
        .perform(
            put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(ADD_PRODUCT))
        .andExpect(status().isOk());
  }
}
