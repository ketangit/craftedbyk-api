package com.craftedbyk.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultHandler;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * A minimal browser for MockMvc tests: keeps cookies, sends {@code Origin}, the double-submit CSRF
 * header and a Turnstile token, and has its own client IP (so rate-limit buckets don't leak between
 * tests). Every response is checked: the API may only ever set the two allowed cookie names.
 */
public final class TestBrowser {

  public static final String APEX = "https://craftedbyk.com";
  public static final String SESSION = "__Host-ck_session";
  public static final String XSRF = "__Host-XSRF-TOKEN";
  public static final String TURNSTILE_OK = "turnstile-test-token";
  public static final String OPS_SESSION = "__Host-ck_ops";
  public static final String OPS_LOGIN = "__Host-ck_ops_login";
  private static final Set<String> ALLOWED_COOKIES = Set.of(SESSION, XSRF, OPS_SESSION, OPS_LOGIN);
  private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

  private final MockMvc mvc;
  private final Map<String, String> cookies = new LinkedHashMap<>();
  private final String ip;
  private String origin = APEX;
  private boolean sendCsrfHeader = true;
  private boolean sendTurnstile = true;

  public TestBrowser(WebApplicationContext context) {
    this.mvc =
        MockMvcBuilders.webAppContextSetup(context)
            .apply(springSecurity())
            .alwaysDo(onlyAllowedCookies())
            .build();
    this.ip = "2001:db8::" + Integer.toHexString(NEXT_IP.getAndIncrement());
  }

  /** Fails the test if any response sets a cookie other than the allowed names. */
  public static ResultHandler onlyAllowedCookies() {
    return result -> {
      for (String header : result.getResponse().getHeaders("Set-Cookie")) {
        String name = header.substring(0, header.indexOf('='));
        assertThat(ALLOWED_COOKIES).as("Set-Cookie name").contains(name);
      }
    };
  }

  public TestBrowser origin(String origin) {
    this.origin = origin;
    return this;
  }

  public TestBrowser withoutCsrfHeader() {
    this.sendCsrfHeader = false;
    return this;
  }

  public TestBrowser withoutTurnstile() {
    this.sendTurnstile = false;
    return this;
  }

  public String ip() {
    return ip;
  }

  public String cookie(String name) {
    return cookies.get(name);
  }

  public void setCookie(String name, String value) {
    cookies.put(name, value);
  }

  public MockMvc mvc() {
    return mvc;
  }

  /** {@code GET /api/session}: picks up the CSRF cookie, as the SPA does before its first write. */
  public TestBrowser fetchCsrf() throws Exception {
    perform(get("/api/session"));
    assertThat(cookies).containsKey(XSRF);
    return this;
  }

  public ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    request.header("X-Client-IP", ip);
    if (origin != null) {
      request.header("Origin", origin);
    }
    if (!cookies.isEmpty()) {
      request.cookie(
          cookies.entrySet().stream()
              .map(e -> new Cookie(e.getKey(), e.getValue()))
              .toArray(Cookie[]::new));
    }
    if (sendCsrfHeader && cookies.containsKey(XSRF)) {
      request.header("X-XSRF-TOKEN", cookies.get(XSRF));
    }
    if (sendTurnstile) {
      request.header("X-Turnstile-Token", TURNSTILE_OK);
    }
    ResultActions actions = mvc.perform(request);
    absorbCookies(actions.andReturn());
    return actions;
  }

  private void absorbCookies(MvcResult result) {
    List<String> headers = result.getResponse().getHeaders("Set-Cookie");
    for (String header : headers) {
      String nameValue = header.split(";", 2)[0];
      String name = nameValue.substring(0, nameValue.indexOf('='));
      String value = nameValue.substring(nameValue.indexOf('=') + 1);
      if (header.contains("Max-Age=0") || value.isEmpty()) {
        cookies.remove(name);
      } else {
        cookies.put(name, value);
      }
    }
  }
}
