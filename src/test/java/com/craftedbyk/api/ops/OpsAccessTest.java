package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

class OpsAccessTest {

  private static boolean granted(OpsAccess access, String assertion) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ops/puzzle.svg");
    if (assertion != null) request.addHeader(OpsAccess.ASSERTION_HEADER, assertion);
    return access.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
  }

  @Test
  void withoutConfigurationEverythingIsDenied() throws Exception {
    OpsAccess access = OpsAccess.create(new OpsProperties("", "", false, null), false);
    assertThat(granted(access, null)).isFalse();
    assertThat(granted(access, OpsApiTest.validToken())).isFalse();
  }

  @Test
  void malformedConfigurationIsTreatedAsMissing() {
    // A team domain outside cloudflareaccess.com is never used as the JWKS host.
    OpsAccess access =
        OpsAccess.create(new OpsProperties("evil.example.com", "a".repeat(64), false, null), false);
    assertThat(granted(access, "x")).isFalse();
  }

  @Test
  void unauthenticatedModeNeedsTheLocalProfile() {
    OpsProperties open = new OpsProperties("", "", true, null);
    assertThatThrownBy(() -> OpsAccess.create(open, false))
        .isInstanceOf(IllegalStateException.class);
    assertThat(granted(OpsAccess.create(open, true), null)).isTrue();
  }

  @Test
  void defaultRefBaseUrlIsTheProductionLink() {
    assertThat(new OpsProperties(null, null, false, null).refBaseUrl())
        .isEqualTo("https://craftedbyk.com/ref?");
  }
}
