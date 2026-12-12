package com.craftedbyk.api.ops;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Google's side of the operator sign-in: the authorization URL, the code exchange and the ID token
 * checks (PLAN.md 15.5). The decoder checks the RS256 signature with Google's keys and the time
 * claims; this class checks the rest.
 */
public class OpsGoogle {

  private static final Logger log = LoggerFactory.getLogger(OpsGoogle.class);
  private static final Set<String> ISSUERS =
      Set.of("https://accounts.google.com", "accounts.google.com");

  private final OpsProperties props;
  private final RestClient client;
  private final JwtDecoder decoder;

  public OpsGoogle(OpsProperties props, RestClient client, JwtDecoder decoder) {
    this.props = props;
    this.client = client;
    this.decoder = decoder;
  }

  URI authorizationUri(String state, String nonce, String codeChallenge) {
    return UriComponentsBuilder.fromUriString(props.googleAuthUri())
        .queryParam("client_id", props.googleClientId())
        .queryParam("redirect_uri", props.callbackUrl())
        .queryParam("response_type", "code")
        .queryParam("scope", "openid email")
        .queryParam("state", state)
        .queryParam("nonce", nonce)
        .queryParam("code_challenge", codeChallenge)
        .queryParam("code_challenge_method", "S256")
        .queryParam("hd", props.hostedDomain())
        .queryParam("prompt", "select_account")
        .encode()
        .build()
        .toUri();
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record TokenResponse(@JsonProperty("id_token") String idToken) {}

  /** Exchanges the code at Google's token endpoint. Returns the ID token, or empty on any error. */
  protected Optional<String> exchange(String code, String verifier) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "authorization_code");
    form.add("code", code);
    form.add("code_verifier", verifier);
    form.add("redirect_uri", props.callbackUrl());
    form.add("client_id", props.googleClientId());
    form.add("client_secret", props.googleClientSecret());
    try {
      TokenResponse res =
          client
              .post()
              .uri(props.googleTokenUri())
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .body(form)
              .retrieve()
              .body(TokenResponse.class);
      return Optional.ofNullable(res).map(TokenResponse::idToken).filter(t -> !t.isBlank());
    } catch (RuntimeException e) {
      // Never log the response body: it can hold tokens.
      log.warn("Ops sign-in: token exchange failed ({})", e.getClass().getSimpleName());
      return Optional.empty();
    }
  }

  /**
   * The verified, lower-case email of the ID token, or empty. Checks: signature and time (the
   * decoder), issuer, audience, nonce, {@code email_verified}, hosted domain.
   */
  Optional<String> verify(String idToken, String expectedNonce) {
    Jwt jwt;
    try {
      jwt = decoder.decode(idToken);
    } catch (JwtException e) {
      log.warn("Ops sign-in: ID token refused ({})", e.getClass().getSimpleName());
      return Optional.empty();
    }
    String iss = jwt.getClaimAsString("iss");
    List<String> aud = jwt.getAudience();
    String email = jwt.getClaimAsString("email");
    String reason =
        !ISSUERS.contains(iss)
            ? "issuer"
            : aud == null || !aud.contains(props.googleClientId())
                ? "audience"
                : !expectedNonce.equals(jwt.getClaimAsString("nonce"))
                    ? "nonce"
                    : !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))
                        ? "email_verified"
                        : !props.hostedDomain().equals(jwt.getClaimAsString("hd"))
                            ? "hosted_domain"
                            : email == null || email.isBlank() ? "email" : null;
    if (reason != null) {
      log.warn("Ops sign-in: ID token refused ({})", reason);
      return Optional.empty();
    }
    return Optional.of(email.trim().toLowerCase(Locale.ROOT));
  }
}
