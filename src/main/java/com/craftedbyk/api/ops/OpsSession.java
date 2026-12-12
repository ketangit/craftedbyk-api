package com.craftedbyk.api.ops;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The two operator cookies (PLAN.md 15.5). The session cookie is {@code base64url(payload) "."
 * base64url(HMAC-SHA256)}; the payload is {@code 1|email|issued|expires|sessionId} (epoch seconds).
 * The login cookie holds {@code state}, {@code nonce} and the PKCE verifier, sealed with
 * AES-256-GCM. Both keys are derived from {@code app.ops.session-key}, so one new key version ends
 * every session.
 */
final class OpsSession {

  /** A verified session. */
  record Session(String email, Instant issuedAt, Instant expiresAt) {}

  /** The values that the callback compares with Google's answer. */
  record Login(String state, String nonce, String verifier) {}

  static final Duration LOGIN_TTL = Duration.ofMinutes(10);
  private static final int MAX_COOKIE = 1024;
  private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder B64D = Base64.getUrlDecoder();
  private static final byte[] LOGIN_AAD =
      "craftedbyk ops login".getBytes(StandardCharsets.US_ASCII);

  private final SecretKeySpec macKey;
  private final SecretKeySpec encKey;
  private final Duration ttl;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  OpsSession(byte[] rawKey, Duration ttl, Clock clock) {
    this.macKey = new SecretKeySpec(derive(rawKey, "craftedbyk ops session"), "HmacSHA256");
    this.encKey = new SecretKeySpec(derive(rawKey, "craftedbyk ops login"), "AES");
    this.ttl = ttl;
    this.clock = clock;
  }

  Duration ttl() {
    return ttl;
  }

  /** A new random value, base64url (no padding): for state, nonce and the PKCE verifier. */
  String randomToken() {
    byte[] b = new byte[32];
    random.nextBytes(b);
    return B64.encodeToString(b);
  }

  // Session cookie

  String issue(String email) {
    if (email.indexOf('|') >= 0) {
      throw new IllegalArgumentException("email");
    }
    long now = clock.instant().getEpochSecond();
    String payload =
        "1|"
            + email
            + "|"
            + now
            + "|"
            + (now + ttl.toSeconds())
            + "|"
            + randomToken().substring(0, 22);
    byte[] p = payload.getBytes(StandardCharsets.UTF_8);
    return B64.encodeToString(p) + "." + B64.encodeToString(mac(p));
  }

  Optional<Session> verify(String value) {
    if (value == null || value.isEmpty() || value.length() > MAX_COOKIE) {
      return Optional.empty();
    }
    int dot = value.indexOf('.');
    if (dot <= 0 || dot != value.lastIndexOf('.')) {
      return Optional.empty();
    }
    try {
      byte[] p = decodeCanonical(value.substring(0, dot));
      byte[] sig = decodeCanonical(value.substring(dot + 1));
      if (!MessageDigest.isEqual(sig, mac(p))) {
        return Optional.empty();
      }
      String[] f = new String(p, StandardCharsets.UTF_8).split("\\|", -1);
      if (f.length != 5 || !"1".equals(f[0]) || f[1].isEmpty()) {
        return Optional.empty();
      }
      long issued = Long.parseLong(f[2]);
      long expires = Long.parseLong(f[3]);
      long now = clock.instant().getEpochSecond();
      // Expired, from the future, or longer than the current TTL (a shorter TTL applies at once).
      if (now >= expires || issued > now + 60 || expires - issued > ttl.toSeconds()) {
        return Optional.empty();
      }
      return Optional.of(
          new Session(f[1], Instant.ofEpochSecond(issued), Instant.ofEpochSecond(expires)));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  // Login cookie

  String sealLogin(Login login) {
    String plain =
        "1|"
            + login.state()
            + "|"
            + login.nonce()
            + "|"
            + login.verifier()
            + "|"
            + clock.instant().getEpochSecond();
    byte[] iv = new byte[12];
    random.nextBytes(iv);
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, encKey, new GCMParameterSpec(128, iv));
      c.updateAAD(LOGIN_AAD);
      byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.US_ASCII));
      return B64.encodeToString(ByteBuffer.allocate(12 + ct.length).put(iv).put(ct).array());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("AES-GCM is not available", e);
    }
  }

  Optional<Login> openLogin(String value) {
    if (value == null || value.isEmpty() || value.length() > MAX_COOKIE) {
      return Optional.empty();
    }
    try {
      byte[] all = decodeCanonical(value);
      if (all.length < 12 + 16) {
        return Optional.empty();
      }
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, encKey, new GCMParameterSpec(128, all, 0, 12));
      c.updateAAD(LOGIN_AAD);
      String plain = new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.US_ASCII);
      String[] f = plain.split("\\|", -1);
      if (f.length != 5 || !"1".equals(f[0])) {
        return Optional.empty();
      }
      long age = clock.instant().getEpochSecond() - Long.parseLong(f[4]);
      if (age < -60 || age > LOGIN_TTL.toSeconds()) {
        return Optional.empty();
      }
      return Optional.of(new Login(f[1], f[2], f[3]));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  // Helpers

  /**
   * Base64url that only accepts the one encoding of the bytes: the spare bits of the last character
   * must be zero, so a changed character never decodes to the same bytes.
   */
  private static byte[] decodeCanonical(String s) {
    byte[] b = B64D.decode(s);
    if (!B64.encodeToString(b).equals(s)) {
      throw new IllegalArgumentException("not canonical base64url");
    }
    return b;
  }

  /** The PKCE S256 challenge of a verifier. */
  static String challenge(String verifier) {
    try {
      return B64.encodeToString(
          MessageDigest.getInstance("SHA-256")
              .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }

  private byte[] mac(byte[] data) {
    try {
      Mac m = Mac.getInstance("HmacSHA256");
      m.init(macKey);
      return m.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }

  private static byte[] derive(byte[] raw, String label) {
    try {
      Mac m = Mac.getInstance("HmacSHA256");
      m.init(new SecretKeySpec(raw, "HmacSHA256"));
      return m.doFinal(label.getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }
}
