package com.craftedbyk.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.craftedbyk.api.security.ClientIpResolver;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Rate limiting keyed on X-Client-IP (PLAN.md sec 3.2, 5.4). */
class RateLimitFilterTest {

  private final AtomicLong nanos = new AtomicLong(0);
  private final RateLimitFilter filter =
      new RateLimitFilter(new ClientIpResolver(), new RateLimitProperties(3, 5, 100), nanos::get);

  private int call(String method, String path, String clientIp) throws Exception {
    MockHttpServletRequest req = new MockHttpServletRequest(method, path);
    req.setRemoteAddr("10.0.0.1"); // the same proxy address for everyone
    if (clientIp != null) {
      req.addHeader("X-Client-IP", clientIp);
    }
    MockHttpServletResponse res = new MockHttpServletResponse();
    filter.doFilter(req, res, new MockFilterChain());
    return res.getStatus();
  }

  @Test
  void heavyBudgetIsPerClientIp() throws Exception {
    for (int i = 0; i < 3; i++) {
      assertThat(call("POST", "/api/puzzle/generate", "198.51.100.1")).isEqualTo(200);
    }
    assertThat(call("POST", "/api/puzzle/generate", "198.51.100.1")).isEqualTo(429);
    // Another visitor behind the same proxy is unaffected.
    assertThat(call("POST", "/api/puzzle/generate", "198.51.100.2")).isEqualTo(200);
  }

  @Test
  void heavyAndGeneralBudgetsAreSeparate() throws Exception {
    for (int i = 0; i < 3; i++) {
      call("POST", "/api/orders", "198.51.100.3");
    }
    assertThat(call("POST", "/api/orders", "198.51.100.3")).isEqualTo(429);
    assertThat(call("GET", "/api/products", "198.51.100.3")).isEqualTo(200);
    assertThat(call("PUT", "/api/cart/items", "198.51.100.3")).isEqualTo(429); // heavy too
    assertThat(call("GET", "/api/ops/orders/x", "198.51.100.3")).isEqualTo(429); // operator
    assertThat(call("POST", "/api/ops/puzzle.svg", "198.51.100.3")).isEqualTo(429);
  }

  @Test
  void budgetRefillsOverAMinute() throws Exception {
    for (int i = 0; i < 3; i++) {
      call("POST", "/api/puzzle/generate", "198.51.100.4");
    }
    assertThat(call("POST", "/api/puzzle/generate", "198.51.100.4")).isEqualTo(429);
    nanos.addAndGet(60_000_000_000L);
    assertThat(call("POST", "/api/puzzle/generate", "198.51.100.4")).isEqualTo(200);
  }

  @Test
  void withoutTheHeaderTheRemoteAddressIsUsed() throws Exception {
    for (int i = 0; i < 5; i++) {
      assertThat(call("GET", "/api/products", null)).isEqualTo(200);
    }
    assertThat(call("GET", "/api/products", null)).isEqualTo(429);
  }

  @Test
  void nonApiPathsAreNotLimited() throws Exception {
    for (int i = 0; i < 10; i++) {
      assertThat(call("GET", "/error", "198.51.100.5")).isEqualTo(200);
    }
  }

  @Test
  void trackedClientsAreCapped() throws Exception {
    RateLimitFilter small =
        new RateLimitFilter(new ClientIpResolver(), new RateLimitProperties(3, 5, 2), nanos::get);
    for (int i = 0; i < 50; i++) {
      MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/products");
      req.addHeader("X-Client-IP", "198.51.100." + i);
      MockHttpServletResponse res = new MockHttpServletResponse();
      small.doFilter(req, res, new MockFilterChain());
      assertThat(res.getStatus()).isEqualTo(200);
    }
  }
}
