package com.craftedbyk.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Cookie attributes as a real servlet container writes them (MockMvc can drop attributes such as
 * SameSite when a filter uses {@code Cookie} instead of a {@code Set-Cookie} header).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealServerCookieTest {

  @LocalServerPort int port;

  @Test
  void csrfCookieHasHostPrefixAttributes() throws Exception {
    HttpResponse<Void> res =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/session"))
                    .header("Origin", "https://craftedbyk.com")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.discarding());
    assertThat(res.statusCode()).isEqualTo(204);
    List<String> cookies = res.headers().allValues("Set-Cookie");
    assertThat(cookies).hasSize(1);
    assertThat(cookies.getFirst())
        .startsWith("__Host-XSRF-TOKEN=")
        .contains("Secure", "SameSite=Strict", "Path=/")
        .doesNotContain("HttpOnly", "Domain=");
  }
}
