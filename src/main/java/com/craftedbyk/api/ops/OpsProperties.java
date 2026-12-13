package com.craftedbyk.api.ops;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Laser-operator endpoints ({@code /api/ops/**}) and the operator's Google sign-in (PLAN.md 15.5).
 *
 * @param allowUnauthenticated skip the sign-in. Only the {@code local} profile can set it: the
 *     application does not start if it is set without that profile.
 * @param refBaseUrl the start of the link in the QR code; the ref ID follows it. Upper case, so
 *     that the link fits QR version 4.
 * @param googleClientId OAuth client ID ({@code APP_OPS_GOOGLE_CLIENT_ID}). Not secret.
 * @param googleClientSecret OAuth client secret ({@code APP_OPS_GOOGLE_CLIENT_SECRET}, Secret
 *     Manager {@code ops-oauth-client-secret}).
 * @param sessionKey base64 of 32 random bytes ({@code APP_OPS_SESSION_KEY}, Secret Manager {@code
 *     ops-session-key}). Signs the session cookie and encrypts the login cookie.
 * @param allowedEmails the operators ({@code APP_OPS_ALLOWED_EMAILS}, comma-separated).
 * @param hostedDomain the Google Workspace / Cloud Identity domain of every operator.
 * @param sessionTtl fixed life of a session from sign-in. Activity does not extend it.
 * @param callbackUrl the redirect URI registered on the OAuth client.
 * @param googleAuthUri Google's authorization endpoint.
 * @param googleTokenUri Google's token endpoint.
 * @param googleJwksUri Google's signing keys.
 */
@ConfigurationProperties("app.ops")
public record OpsProperties(
    boolean allowUnauthenticated,
    String refBaseUrl,
    String googleClientId,
    String googleClientSecret,
    String sessionKey,
    List<String> allowedEmails,
    String hostedDomain,
    Duration sessionTtl,
    String callbackUrl,
    String googleAuthUri,
    String googleTokenUri,
    String googleJwksUri) {

  public OpsProperties {
    refBaseUrl = orDefault(refBaseUrl, "HTTPS://CRAFTEDBYK.COM/R/");
    googleClientId = trim(googleClientId);
    googleClientSecret = trim(googleClientSecret);
    sessionKey = trim(sessionKey);
    allowedEmails =
        allowedEmails == null
            ? List.of()
            : allowedEmails.stream()
                .map(e -> e == null ? "" : e.trim().toLowerCase(Locale.ROOT))
                .filter(e -> !e.isEmpty())
                .distinct()
                .toList();
    hostedDomain = orDefault(hostedDomain, "craftedbyk.com").toLowerCase(Locale.ROOT);
    sessionTtl =
        sessionTtl == null || sessionTtl.isNegative() || sessionTtl.isZero()
            ? Duration.ofHours(1)
            : sessionTtl;
    callbackUrl = orDefault(callbackUrl, "https://craftedbyk.com/api/ops/callback");
    googleAuthUri = orDefault(googleAuthUri, "https://accounts.google.com/o/oauth2/v2/auth");
    googleTokenUri = orDefault(googleTokenUri, "https://oauth2.googleapis.com/token");
    googleJwksUri = orDefault(googleJwksUri, "https://www.googleapis.com/oauth2/v3/certs");
  }

  /** The decoded session key, or null if it is missing or not 32 bytes of base64. */
  byte[] sessionKeyBytes() {
    try {
      byte[] raw = Base64.getDecoder().decode(sessionKey);
      return raw.length == 32 ? raw : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** True when every value that the sign-in needs is present and valid. */
  boolean signInConfigured() {
    return !googleClientId.isEmpty()
        && !googleClientSecret.isEmpty()
        && sessionKeyBytes() != null
        && !allowedEmails.isEmpty()
        && allowedEmails.stream().allMatch(e -> e.endsWith("@" + hostedDomain));
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }

  private static String orDefault(String s, String fallback) {
    return s == null || s.isBlank() ? fallback : s.trim();
  }
}
