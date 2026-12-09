package com.craftedbyk.api.ops;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Grants {@code /api/ops/**} only with a valid Cloudflare Access JWT in {@code
 * Cf-Access-Jwt-Assertion}: RS256 signature from the team's JWKS, the team issuer, the application
 * AUD tag, not expired, and an email claim. Cloudflare Access already blocks the request at the
 * edge; this check makes sure that the API does not trust the network path alone. Fails closed: no
 * configuration means no access.
 */
public final class OpsAccess implements AuthorizationManager<RequestAuthorizationContext> {

  public static final String ASSERTION_HEADER = "Cf-Access-Jwt-Assertion";

  private static final Logger log = LoggerFactory.getLogger(OpsAccess.class);
  private static final Pattern TEAM_DOMAIN =
      Pattern.compile("^[a-z0-9-]+\\.cloudflareaccess\\.com$");
  private static final Pattern AUD = Pattern.compile("^[0-9a-f]{64}$");

  private final JwtDecoder decoder; // null: deny everything
  private final boolean allowUnauthenticated;

  OpsAccess(JwtDecoder decoder, boolean allowUnauthenticated) {
    this.decoder = decoder;
    this.allowUnauthenticated = allowUnauthenticated;
  }

  /**
   * Builds the check from the properties. {@code localProfile} must be true for {@code
   * allowUnauthenticated}; if not, start-up fails so a production misconfiguration is loud.
   */
  public static OpsAccess create(OpsProperties props, boolean localProfile) {
    if (props.allowUnauthenticated()) {
      if (!localProfile) {
        throw new IllegalStateException(
            "app.ops.allow-unauthenticated is permitted only with the local profile");
      }
      log.warn("Ops endpoints are open without Cloudflare Access (local profile)");
      return new OpsAccess(null, true);
    }
    String team = props.accessTeamDomain();
    String aud = props.accessAud();
    if (!TEAM_DOMAIN.matcher(team).matches() || !AUD.matcher(aud).matches()) {
      log.info("Ops endpoints are closed: Cloudflare Access is not configured");
      return new OpsAccess(null, false);
    }
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri("https://" + team + "/cdn-cgi/access/certs")
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .validateType(false)
            .build();
    decoder.setJwtValidator(validator("https://" + team, aud));
    return new OpsAccess(decoder, false);
  }

  /** Issuer, audience, time and email checks. Package-private for the tests. */
  static OAuth2TokenValidator<Jwt> validator(String issuer, String aud) {
    return new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(issuer),
        new JwtClaimValidator<List<String>>("aud", a -> a != null && a.contains(aud)),
        new JwtClaimValidator<String>("email", e -> e != null && !e.isBlank()));
  }

  @Override
  public AuthorizationResult authorize(
      Supplier<? extends Authentication> authentication, RequestAuthorizationContext context) {
    HttpServletRequest request = context.getRequest();
    if (allowUnauthenticated) {
      return new AuthorizationDecision(true);
    }
    String token = request.getHeader(ASSERTION_HEADER);
    if (decoder == null || token == null || token.isBlank()) {
      return new AuthorizationDecision(false);
    }
    try {
      decoder.decode(token);
      return new AuthorizationDecision(true);
    } catch (JwtException e) {
      // Never log the token. The reason is enough to find a configuration error.
      log.warn("Ops access denied: {}", e.getClass().getSimpleName());
      return new AuthorizationDecision(false);
    }
  }
}
