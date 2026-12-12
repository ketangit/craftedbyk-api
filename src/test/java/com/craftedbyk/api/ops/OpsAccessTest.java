package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

class OpsAccessTest {

  /** A PUBLIC test value: the base64 of 32 ASCII characters. Never a real key. */
  static final String KEY =
      java.util.Base64.getEncoder()
          .encodeToString(
              "craftedbyk-local-test-ops-key-32"
                  .getBytes(java.nio.charset.StandardCharsets.US_ASCII));

  static OpsProperties props(String clientId, String secret, String key, List<String> emails) {
    return new OpsProperties(
        false, null, clientId, secret, key, emails, null, null, null, null, null, null);
  }

  static OpsProperties complete() {
    return props("id", "secret", KEY, List.of("ketan@craftedbyk.com"));
  }

  private static boolean granted(OpsAccess access, String cookie) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ops/puzzle.svg");
    if (cookie != null) request.setCookies(new Cookie(OpsAccess.SESSION_COOKIE, cookie));
    return access.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
  }

  @Test
  void aValidSessionOfAnOperatorIsGranted() {
    OpsAccess access = OpsAccess.create(complete(), false, Clock.systemUTC());
    assertThat(access.signInAvailable()).isTrue();
    assertThat(granted(access, access.sessions().issue("ketan@craftedbyk.com"))).isTrue();
    assertThat(granted(access, null)).isFalse();
  }

  @Test
  void aRemovedOperatorLosesAccessAtTheNextRequest() {
    String cookie =
        OpsAccess.create(complete(), false, Clock.systemUTC())
            .sessions()
            .issue("ketan@craftedbyk.com");
    OpsAccess later =
        OpsAccess.create(
            props("id", "secret", KEY, List.of("other@craftedbyk.com")), false, Clock.systemUTC());
    assertThat(granted(later, cookie)).isFalse();
  }

  @Test
  void incompleteOrInvalidConfigurationClosesEverything() {
    for (OpsProperties p :
        List.of(
            props("", "", "", List.of()),
            props("", "secret", KEY, List.of("ketan@craftedbyk.com")),
            props("id", "", KEY, List.of("ketan@craftedbyk.com")),
            props("id", "secret", "", List.of("ketan@craftedbyk.com")),
            props("id", "secret", "c2hvcnQ=", List.of("ketan@craftedbyk.com")), // 5 bytes
            props("id", "secret", "not base64!", List.of("ketan@craftedbyk.com")),
            props("id", "secret", KEY, List.of()),
            props("id", "secret", KEY, List.of("someone@gmail.com")))) { // outside the domain
      OpsAccess access = OpsAccess.create(p, false, Clock.systemUTC());
      assertThat(access.signInAvailable()).isFalse();
      assertThat(granted(access, "anything")).isFalse();
    }
  }

  @Test
  void unauthenticatedModeNeedsTheLocalProfile() {
    OpsProperties open =
        new OpsProperties(true, null, null, null, null, null, null, null, null, null, null, null);
    assertThatThrownBy(() -> OpsAccess.create(open, false, Clock.systemUTC()))
        .isInstanceOf(IllegalStateException.class);
    assertThat(granted(OpsAccess.create(open, true, Clock.systemUTC()), null)).isTrue();
  }

  @Test
  void defaults() {
    OpsProperties p = props(null, null, null, List.of(" Ketan@CraftedByK.com ", ""));
    assertThat(p.refBaseUrl()).isEqualTo("https://craftedbyk.com/ref?");
    assertThat(p.sessionTtl()).isEqualTo(Duration.ofHours(1));
    assertThat(p.hostedDomain()).isEqualTo("craftedbyk.com");
    assertThat(p.callbackUrl()).isEqualTo("https://craftedbyk.com/api/ops/callback");
    assertThat(p.allowedEmails()).containsExactly("ketan@craftedbyk.com");
  }
}
