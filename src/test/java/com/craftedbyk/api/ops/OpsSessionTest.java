package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class OpsSessionTest {

  private static final byte[] KEY = Base64.getDecoder().decode(OpsAccessTest.KEY);
  private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

  private static OpsSession at(Instant now) {
    return new OpsSession(KEY, Duration.ofHours(1), Clock.fixed(now, ZoneOffset.UTC));
  }

  @Test
  void aSessionLastsExactlyOneHour() {
    String cookie = at(T0).issue("ketan@craftedbyk.com");
    OpsSession.Session s = at(T0.plusSeconds(3599)).verify(cookie).orElseThrow();
    assertThat(s.email()).isEqualTo("ketan@craftedbyk.com");
    assertThat(s.expiresAt()).isEqualTo(T0.plusSeconds(3600));
    assertThat(at(T0.plusSeconds(3600)).verify(cookie)).isEmpty();
  }

  @Test
  void aShorterTtlAppliesToOldCookies() {
    String cookie = at(T0).issue("ketan@craftedbyk.com");
    OpsSession shorter =
        new OpsSession(KEY, Duration.ofMinutes(30), Clock.fixed(T0, ZoneOffset.UTC));
    assertThat(shorter.verify(cookie)).isEmpty();
  }

  @Test
  void changedOrForeignCookiesAreRefused() {
    String cookie = at(T0).issue("ketan@craftedbyk.com");
    OpsSession now = at(T0.plusSeconds(10));
    for (int i = 0; i < cookie.length(); i++) {
      char c = cookie.charAt(i) == 'A' ? 'B' : 'A';
      String changed = cookie.substring(0, i) + c + cookie.substring(i + 1);
      assertThat(now.verify(changed)).as("char " + i).isEmpty();
    }
    byte[] otherKey = KEY.clone();
    otherKey[0] ^= 1;
    OpsSession other =
        new OpsSession(otherKey, Duration.ofHours(1), Clock.fixed(T0, ZoneOffset.UTC));
    assertThat(other.verify(cookie)).isEmpty();
    assertThat(now.verify(null)).isEmpty();
    assertThat(now.verify("a.b.c")).isEmpty();
    assertThat(now.verify("x".repeat(2000))).isEmpty();
  }

  @Test
  void aNonCanonicalLastCharacterIsRefused() {
    // 32 MAC bytes = 43 base64url characters: the last one has 2 spare bits. Setting one of them
    // decodes to the same bytes in a lenient decoder; the cookie must still be refused.
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    String cookie = at(T0).issue("ketan@craftedbyk.com");
    int last = alphabet.indexOf(cookie.charAt(cookie.length() - 1));
    String spare = cookie.substring(0, cookie.length() - 1) + alphabet.charAt(last ^ 1);
    assertThat(at(T0).verify(cookie)).isPresent();
    assertThat(at(T0).verify(spare)).isEmpty();
  }

  @Test
  void theLoginCookieRoundTripsForTenMinutes() {
    OpsSession.Login login = new OpsSession.Login("state1", "nonce1", "verifier1");
    String sealed = at(T0).sealLogin(login);
    assertThat(at(T0.plusSeconds(600)).openLogin(sealed)).contains(login);
    assertThat(at(T0.plusSeconds(601)).openLogin(sealed)).isEmpty();
    assertThat(at(T0).openLogin(sealed.substring(0, sealed.length() - 2))).isEmpty();
    assertThat(sealed).doesNotContain("state1");
    // A new IV each time.
    assertThat(at(T0).sealLogin(login)).isNotEqualTo(sealed);
  }

  @Test
  void pkceChallengeMatchesRfc7636() {
    assertThat(OpsSession.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        .isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
  }
}
