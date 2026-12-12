package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.craftedbyk.api.puzzle.api.PuzzleRequest;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.jayway.jsonpath.JsonPath;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** /api/ops/** with a Cloudflare Access JWT signed by a test key. */
class OpsApiTest extends ApiTestBase {

  @Autowired RefIds refIds;

  static final String TEAM = "https://craftedbyk-test.cloudflareaccess.com";
  static final String AUD = "a".repeat(64);
  static final RSAKey KEY = newKey();
  static final RSAKey OTHER_KEY = newKey();

  private static RSAKey newKey() {
    try {
      return new RSAKeyGenerator(2048).keyID("test").generate();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @TestConfiguration
  static class AccessWithTestKey {
    @Bean
    @Primary
    OpsAccess testOpsAccess() throws Exception {
      NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
      decoder.setJwtValidator(OpsAccess.validator(TEAM, AUD));
      return new OpsAccess(decoder, false);
    }
  }

  static String token(RSAKey key, String issuer, String aud, Instant exp, String email)
      throws Exception {
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .audience(List.of(aud))
            .subject("operator-1")
            .issueTime(Date.from(Instant.now().minusSeconds(60)))
            .expirationTime(Date.from(exp));
    if (email != null) claims.claim("email", email);
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .type(JOSEObjectType.JWT)
                .build(),
            claims.build());
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  static String validToken() throws Exception {
    return token(KEY, TEAM, AUD, Instant.now().plusSeconds(600), "ops@craftedbyk.com");
  }

  static final String SPEC =
      """
      {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
       "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR"}
      """;

  private TestBrowser operator;

  @BeforeEach
  void setup() throws Exception {
    operator = browser();
  }

  private static MockHttpServletRequestBuilder svgRequest(String body) {
    return post("/api/ops/puzzle.svg").contentType(MediaType.APPLICATION_JSON).content(body);
  }

  @Test
  void withoutTheAccessAssertionEverythingIsForbidden() throws Exception {
    operator
        .perform(get("/api/ops/orders/AAAAAAAAAAAAAAAAAAAAAA"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("forbidden"));
    operator
        .perform(svgRequest(SPEC))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("forbidden"));
  }

  @Test
  void newOperatorEndpointsNeedTheAssertion() throws Exception {
    String refId =
        refIds.encode(
            new PuzzleRequest(
                    42, false, 8, 8, 6.0, null, 6, 4, 4, 12, TileShape.CIRCULAR, null, null)
                .toSpec());
    operator.perform(get("/api/ops/ref/" + refId)).andExpect(status().isForbidden());
    operator
        .perform(
            post("/api/ops/puzzle/geometry").contentType(MediaType.APPLICATION_JSON).content(SPEC))
        .andExpect(status().isForbidden());
  }

  @Test
  void operatorReadsARefIdAndGetsTheGeometry() throws Exception {
    String refId =
        refIds.encode(
            new PuzzleRequest(
                    42, false, 8, 8, 6.0, null, 6, 4, 4, 12, TileShape.CIRCULAR, null, null)
                .toSpec());
    operator
        .perform(get("/api/ops/ref/" + refId).header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "private, no-store"))
        .andExpect(jsonPath("$.params.seed").value(42.0))
        .andExpect(jsonPath("$.params.ncols").value(8))
        .andExpect(jsonPath("$.refUrl").value("https://craftedbyk.com/ref?" + refId));
    operator
        .perform(
            get("/api/ops/ref/not-a-ref-id-at-all")
                .header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isNotFound());
    operator
        .perform(
            post("/api/ops/puzzle/geometry")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SPEC)
                .header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pieceCount").value(5))
        .andExpect(jsonPath("$.refId").value(refId))
        .andExpect(jsonPath("$.refUrl").value("https://craftedbyk.com/ref?" + refId))
        .andExpect(jsonPath("$.piecePaths", hasSize(5)))
        .andExpect(jsonPath("$.framePath").isString());
  }

  @Test
  void invalidAssertionsAreForbidden() throws Exception {
    Instant later = Instant.now().plusSeconds(600);
    for (String bad :
        List.of(
            token(OTHER_KEY, TEAM, AUD, later, "ops@craftedbyk.com"), // wrong signer
            token(KEY, TEAM, "b".repeat(64), later, "ops@craftedbyk.com"), // other application
            token(KEY, "https://evil.cloudflareaccess.com", AUD, later, "ops@craftedbyk.com"),
            token(KEY, TEAM, AUD, Instant.now().minusSeconds(600), "ops@craftedbyk.com"),
            token(KEY, TEAM, AUD, later, null), // no email: a service token, not a person
            "not-a-jwt")) {
      operator
          .perform(svgRequest(SPEC).header(OpsAccess.ASSERTION_HEADER, bad))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void operatorGetsALightBurnSvgWithTheRefQr() throws Exception {
    String refId =
        refIds.encode(
            new com.craftedbyk.api.puzzle.api.PuzzleRequest(
                    42,
                    false,
                    8,
                    8,
                    6.0,
                    null,
                    6,
                    4,
                    4,
                    12,
                    com.craftedbyk.api.puzzle.generator.TileShape.CIRCULAR,
                    null,
                    null)
                .toSpec());
    String svg =
        operator
            .perform(svgRequest(SPEC).header(OpsAccess.ASSERTION_HEADER, validToken()))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("image/svg+xml"))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition",
                        "attachment; filename=\"craftedbyk-" + refId + ".svg\""))
            .andExpect(header().string("Cache-Control", "private, no-store"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(svg)
        .contains("<desc>https://craftedbyk.com/ref?" + refId + "</desc>")
        .contains("<g id=\"pieces-color\"")
        .contains("<g id=\"qr-back\"")
        .contains("<g id=\"cut\">");
  }

  @Test
  void nonDeterministicSpecIsRejected() throws Exception {
    operator
        .perform(
            svgRequest(SPEC.replace("\"nonDeterministic\":false", "\"nonDeterministic\":true"))
                .header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("seed_required"));
  }

  @Test
  void operatorReadsAnOrderWithARefLinkForEachLine() throws Exception {
    TestBrowser shopper = browser();
    shopper
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"customSpec\":"
                        + SPEC.replace("\"frame\":6.0", "\"frame\":6.0,\"panelShape\":\"CIRCLE\"")
                        + ",\"material\":\"WALNUT\",\"quantity\":2}"))
        .andExpect(status().isOk());
    shopper
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":1,\"quantity\":1}"))
        .andExpect(status().isOk());
    String placed =
        shopper
            .perform(
                post("/api/orders")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"customerName":"Ada Lovelace","email":"ada@example.com",
                         "addressLine":"1 Analytical Way","city":"London","postalCode":"N1 9GU",
                         "country":"GB"}
                        """))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String orderRef = JsonPath.read(placed, "$.orderRef");

    // The shopper cannot use the operator endpoint, even for their own order.
    shopper.perform(get("/api/ops/orders/" + orderRef)).andExpect(status().isForbidden());

    String body =
        operator
            .perform(
                get("/api/ops/orders/" + orderRef).header(OpsAccess.ASSERTION_HEADER, validToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orderRef").value(orderRef))
            .andExpect(jsonPath("$.customerName").value("Ada Lovelace"))
            .andExpect(jsonPath("$.email").doesNotExist())
            .andExpect(jsonPath("$.addressLine").doesNotExist())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].quantity").value(2))
            .andExpect(jsonPath("$.items[0].material").value("WALNUT"))
            .andExpect(jsonPath("$.items[0].params.panelShape").value("CIRCLE"))
            .andExpect(jsonPath("$.items[0].params.panelDiameter").value(110.0))
            .andExpect(jsonPath("$.items[1].params.shape").exists())
            .andExpect(jsonPath("$.items[0].refUrl", startsWith("https://craftedbyk.com/ref?")))
            .andExpect(jsonPath("$.items[1].refUrl", containsString("ref?")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String refId = JsonPath.read(body, "$.items[0].refId");
    assertThat(refIds.decode(refId)).isPresent();
    assertThat(refIds.decode(refId).orElseThrow().panelShape.name()).isEqualTo("CIRCLE");
  }

  @Test
  void unknownAndMalformedOrderRefsAreNotFound() throws Exception {
    operator
        .perform(
            get("/api/ops/orders/AAAAAAAAAAAAAAAAAAAAAA")
                .header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isNotFound());
    operator
        .perform(get("/api/ops/orders/bad").header(OpsAccess.ASSERTION_HEADER, validToken()))
        .andExpect(status().isNotFound());
  }
}
