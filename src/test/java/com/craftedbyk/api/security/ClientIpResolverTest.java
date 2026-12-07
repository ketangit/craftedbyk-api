package com.craftedbyk.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

  private final ClientIpResolver resolver = new ClientIpResolver();

  private String resolve(String header) {
    MockHttpServletRequest req = new MockHttpServletRequest();
    req.setRemoteAddr("10.0.0.1");
    if (header != null) {
      req.addHeader("X-Client-IP", header);
    }
    return resolver.resolve(req);
  }

  @Test
  void usesTheWorkerHeader() {
    assertThat(resolve("203.0.113.7")).isEqualTo("203.0.113.7");
    assertThat(resolve(" 2001:db8::1 ")).isEqualTo("2001:db8::1");
  }

  @Test
  void fallsBackToTheRemoteAddress() {
    assertThat(resolve(null)).isEqualTo("10.0.0.1");
    assertThat(resolve("not an ip; drop table")).isEqualTo("10.0.0.1");
    assertThat(resolve("1.2.3.4, 5.6.7.8")).isEqualTo("10.0.0.1");
  }
}
