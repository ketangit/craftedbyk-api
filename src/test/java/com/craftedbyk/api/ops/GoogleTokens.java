package com.craftedbyk.api.ops;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Google ID tokens for the tests, signed with an in-memory test key (never written anywhere).
 * {@code overrides}: {@code email}, {@code hd}, {@code email_verified}, {@code aud}, {@code iss},
 * {@code nonce}, {@code expired} (true), {@code signer} ("other": a key Google does not have).
 */
final class GoogleTokens {

  static final String CLIENT_ID = "test-client.apps.googleusercontent.com";
  private static final RSAKey KEY = newKey("google-test");
  private static final RSAKey OTHER = newKey("other");

  private GoogleTokens() {}

  private static RSAKey newKey(String kid) {
    try {
      return new RSAKeyGenerator(2048).keyID(kid).generate();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** Same checks as production ({@code OpsConfig}): RS256 with the key, default time checks. */
  static JwtDecoder decoder() {
    try {
      NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
      d.setJwtValidator(JwtValidators.createDefault());
      return d;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String token(String email, String nonce, Map<String, Object> overrides) {
    Instant now = Instant.now();
    boolean expired = Boolean.TRUE.equals(overrides.get("expired"));
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer((String) overrides.getOrDefault("iss", "https://accounts.google.com"))
            .audience(List.of((String) overrides.getOrDefault("aud", CLIENT_ID)))
            .subject("1234567890")
            .issueTime(Date.from(now.minusSeconds(expired ? 7200 : 10)))
            .expirationTime(Date.from(expired ? now.minusSeconds(3600) : now.plusSeconds(3600)))
            .claim("email", overrides.getOrDefault("email", email))
            .claim("email_verified", overrides.getOrDefault("email_verified", true))
            .claim("hd", overrides.getOrDefault("hd", "craftedbyk.com"))
            .claim("nonce", overrides.getOrDefault("nonce", nonce))
            .build();
    RSAKey key = "other".equals(overrides.get("signer")) ? OTHER : KEY;
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256)
                  .keyID(key.getKeyID())
                  .type(JOSEObjectType.JWT)
                  .build(),
              claims);
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
