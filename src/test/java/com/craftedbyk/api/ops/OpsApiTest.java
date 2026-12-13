package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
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
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.shop.Material;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The operator endpoints behind the Google sign-in. Google is replaced: the test passes a signed ID
 * token as the authorization "code", and {@link FakeGoogle} returns it from the exchange.
 */
class OpsApiTest extends ApiTestBase {

  static final String OPERATOR = "ketan@craftedbyk.com";

  @Autowired RefIds refIds;
  @Autowired FakeGoogle google;

  /** Google's exchange replaced; the real ID token checks run with the test key. */
  static class FakeGoogle extends OpsGoogle {
    String lastVerifier;

    FakeGoogle(OpsProperties props) {
      super(props, RestClient.create(), GoogleTokens.decoder());
    }

    @Override
    protected Optional<String> exchange(String code, String verifier) {
      lastVerifier = verifier;
      return Optional.of(code);
    }
  }

  @TestConfiguration
  static class FakeGoogleConfig {
    @Bean
    @Primary
    FakeGoogle fakeGoogle(OpsProperties props) {
      return new FakeGoogle(props);
    }
  }

  static final String SPEC =
      """
      {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
       "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR"}
      """;

  /** The coaster preset as raw parameters: it has a ref ID. */
  static final String COASTER_SPEC =
      """
      {"seed":42,"nonDeterministic":false,"ncols":14,"nrows":14,
       "tileRadius":4.0,"frame":5.0,"frameCorner":0.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR",
       "panelShape":"CIRCLE","panelDiameter":120.0}
      """;

  private static final String REF_BASE = "HTTPS://CRAFTEDBYK.COM/R/";

  private TestBrowser operator;

  @BeforeEach
  void setup() throws Exception {
    operator = browser();
    assertThat(signIn(operator, Map.of())).isEqualTo(OpsLoginController.OPS_PAGE);
  }

  /**
   * Runs login and callback. {@code claims} changes the ID token. Returns the callback Location.
   */
  private String signIn(TestBrowser browser, Map<String, Object> claims) throws Exception {
    String location =
        browser
            .perform(get("/api/ops/login"))
            .andExpect(status().isFound())
            .andReturn()
            .getResponse()
            .getHeader("Location");
    Map<String, String> q =
        UriComponentsBuilder.fromUri(URI.create(location))
            .build()
            .getQueryParams()
            .toSingleValueMap();
    String nonce = (String) claims.getOrDefault("nonce", q.get("nonce"));
    String idToken = GoogleTokens.token(OPERATOR, nonce, claims);
    return browser
        .perform(get("/api/ops/callback").param("code", idToken).param("state", q.get("state")))
        .andExpect(status().isFound())
        .andReturn()
        .getResponse()
        .getHeader("Location");
  }

  private static MockHttpServletRequestBuilder svgRequest(String body) {
    return post("/api/ops/puzzle.svg").contentType(MediaType.APPLICATION_JSON).content(body);
  }

  @Test
  void loginRedirectsToGoogleWithPkceAndTheHostedDomain() throws Exception {
    TestBrowser b = browser();
    var res =
        b.perform(get("/api/ops/login")).andExpect(status().isFound()).andReturn().getResponse();
    URI location = URI.create(res.getHeader("Location"));
    Map<String, String> q =
        UriComponentsBuilder.fromUri(location).build().getQueryParams().toSingleValueMap();
    assertThat(location.getHost()).isEqualTo("accounts.google.com");
    assertThat(q)
        .containsEntry("client_id", "test-client.apps.googleusercontent.com")
        .containsEntry("redirect_uri", "https://craftedbyk.com/api/ops/callback")
        .containsEntry("response_type", "code")
        .containsEntry("code_challenge_method", "S256")
        .containsEntry("hd", "craftedbyk.com")
        .containsKeys("state", "nonce", "code_challenge");
    assertThat(q.get("scope")).isIn("openid email", "openid%20email");
    String loginCookie = res.getHeader("Set-Cookie");
    assertThat(loginCookie)
        .startsWith(OpsAccess.LOGIN_COOKIE + "=")
        .contains("HttpOnly", "Secure", "Path=/", "SameSite=Lax", "Max-Age=600")
        .doesNotContain("Domain");
    // The callback gets the verifier whose S256 challenge went to Google.
    String idToken = GoogleTokens.token(OPERATOR, q.get("nonce"), Map.of());
    b.perform(get("/api/ops/callback").param("code", idToken).param("state", q.get("state")))
        .andExpect(status().isFound());
    assertThat(OpsSession.challenge(google.lastVerifier)).isEqualTo(q.get("code_challenge"));
  }

  @Test
  void callbackSetsAOneHourStrictSessionCookie() throws Exception {
    TestBrowser b = browser();
    String location =
        b.perform(get("/api/ops/login")).andReturn().getResponse().getHeader("Location");
    Map<String, String> q =
        UriComponentsBuilder.fromUri(URI.create(location))
            .build()
            .getQueryParams()
            .toSingleValueMap();
    List<String> cookies =
        b.perform(
                get("/api/ops/callback")
                    .param("code", GoogleTokens.token(OPERATOR, q.get("nonce"), Map.of()))
                    .param("state", q.get("state")))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "/ops"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn()
            .getResponse()
            .getHeaders("Set-Cookie");
    assertThat(cookies)
        .anySatisfy(
            c -> assertThat(c).startsWith(OpsAccess.LOGIN_COOKIE + "=;").contains("Max-Age=0"))
        .anySatisfy(c ->
            assertThat(c)
                .startsWith(OpsAccess.SESSION_COOKIE + "=")
                .contains("HttpOnly", "Secure", "Path=/", "SameSite=Strict", "Max-Age=3600")
                .doesNotContain("Domain"));
    b.perform(get("/api/ops/me"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value(OPERATOR))
        .andExpect(jsonPath("$.expiresAt").isString())
        .andExpect(header().string("Cache-Control", "private, no-store"));
  }

  @Test
  void withoutASessionEveryOperatorEndpointAsksForSignIn() throws Exception {
    TestBrowser stranger = browser();
    for (MockHttpServletRequestBuilder r :
        List.of(
            get("/api/ops/me"),
            get("/api/ops/orders/AAAAAAAAAAAAAAAAAAAAAA"),
            get("/api/ops/ref/AAAA"),
            svgRequest(SPEC),
            post("/api/ops/puzzle/geometry").contentType(MediaType.APPLICATION_JSON).content(SPEC),
            post("/api/ops/logout"))) {
      stranger
          .perform(r)
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.error").value("ops_sign_in"));
    }
  }

  @Test
  void forgedOrAlteredSessionCookiesAreRefused() throws Exception {
    String good = operator.cookie(OpsAccess.SESSION_COOKIE);
    String flipped = (good.charAt(3) == 'A' ? "B" : "A");
    for (String bad :
        List.of(
            good.substring(0, 3) + flipped + good.substring(4),
            good + "x",
            "bm90LWEtc2Vzc2lvbg.c2ln",
            "")) {
      TestBrowser b = browser();
      b.setCookie(OpsAccess.SESSION_COOKIE, bad);
      b.perform(get("/api/ops/me")).andExpect(status().isUnauthorized());
    }
  }

  @Test
  void refusedSignInsGoBackToOpsWithoutASession() throws Exception {
    List<Map<String, Object>> bad =
        List.of(
            Map.of("email", "someone@craftedbyk.com"), // not an operator
            Map.of("hd", "example.com"), // other domain
            Map.of("email_verified", false),
            Map.of("aud", "other-client.apps.googleusercontent.com"),
            Map.of("iss", "https://evil.example.com"),
            Map.of("nonce", "replayed-nonce"),
            Map.of("expired", true),
            Map.of("signer", "other"));
    for (Map<String, Object> claims : bad) {
      TestBrowser b = browser();
      assertThat(signIn(b, claims)).as(claims.toString()).isEqualTo(OpsLoginController.FAILED_PAGE);
      assertThat(b.cookie(OpsAccess.SESSION_COOKIE)).as(claims.toString()).isNull();
    }
  }

  @Test
  void callbackNeedsTheLoginCookieAndItsState() throws Exception {
    String idToken = GoogleTokens.token(OPERATOR, "n", Map.of());
    // No login cookie.
    browser()
        .perform(get("/api/ops/callback").param("code", idToken).param("state", "s"))
        .andExpect(header().string("Location", OpsLoginController.FAILED_PAGE));
    // Wrong state.
    TestBrowser b = browser();
    b.perform(get("/api/ops/login"));
    b.perform(get("/api/ops/callback").param("code", idToken).param("state", "wrong"))
        .andExpect(header().string("Location", OpsLoginController.FAILED_PAGE));
    // Google reported an error.
    b.perform(get("/api/ops/login"));
    b.perform(get("/api/ops/callback").param("error", "access_denied").param("state", "s"))
        .andExpect(header().string("Location", OpsLoginController.FAILED_PAGE));
    assertThat(b.cookie(OpsAccess.SESSION_COOKIE)).isNull();
  }

  @Test
  void logoutEndsTheSession() throws Exception {
    operator
        .perform(post("/api/ops/logout"))
        .andExpect(status().isNoContent())
        .andExpect(header().string("Set-Cookie", startsWith(OpsAccess.SESSION_COOKIE + "=;")));
    operator.perform(get("/api/ops/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void logoutNeedsTheCsrfHeader() throws Exception {
    operator.withoutCsrfHeader().perform(post("/api/ops/logout")).andExpect(status().isForbidden());
  }

  private String coasterRefId(Material material) {
    return refIds
        .encode(PuzzlePreset.COASTER.spec(Difficulty.EXPERT, 42, false), material)
        .orElseThrow();
  }

  @Test
  void operatorReadsARefIdAndGetsTheGeometry() throws Exception {
    String refId = coasterRefId(Material.BIRCH_PLY);
    operator
        .perform(get("/api/ops/ref/" + refId))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "private, no-store"))
        .andExpect(jsonPath("$.params.seed").value(42.0))
        .andExpect(jsonPath("$.params.ncols").value(14))
        .andExpect(jsonPath("$.material").value("BIRCH_PLY"))
        .andExpect(jsonPath("$.refUrl").value(REF_BASE + refId));
    operator.perform(get("/api/ops/ref/not-a-ref-id-at-all")).andExpect(status().isNotFound());
    // The geometry of preset parameters carries the colored ref ID.
    String colored = coasterRefId(Material.BIRCH_PLY_COLORED);
    operator
        .perform(
            post("/api/ops/puzzle/geometry")
                .contentType(MediaType.APPLICATION_JSON)
                .content(COASTER_SPEC))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refId").value(colored))
        .andExpect(jsonPath("$.refUrl").value(REF_BASE + colored))
        .andExpect(jsonPath("$.frameColor").value("#4A3526"));
    // Raw parameters that are not a preset have no ref ID.
    operator
        .perform(
            post("/api/ops/puzzle/geometry").contentType(MediaType.APPLICATION_JSON).content(SPEC))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pieceCount").value(5))
        .andExpect(jsonPath("$.refId").doesNotExist())
        .andExpect(jsonPath("$.refUrl").doesNotExist())
        .andExpect(jsonPath("$.piecePaths", hasSize(5)))
        .andExpect(jsonPath("$.pieceColors", hasSize(5)))
        .andExpect(jsonPath("$.pieceColors[0]", matchesPattern("^#[0-9A-F]{6}$")))
        .andExpect(jsonPath("$.frameColor").value("#4A3526"))
        .andExpect(jsonPath("$.framePath").isString());
  }

  @Test
  void operatorGetsALightBurnSvgWithTheRefQr() throws Exception {
    String refId = coasterRefId(Material.BIRCH_PLY_COLORED);
    String svg =
        operator
            .perform(svgRequest(COASTER_SPEC))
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
        .contains("<desc>" + REF_BASE + refId + "</desc>")
        .contains("<path id=\"qr\"")
        .contains("<g id=\"pieces-color\"")
        .contains("<g id=\"bottom-engrave\"")
        .contains("<g id=\"bottom-cut\"")
        .contains("<g id=\"cut\">");
  }

  @Test
  void rawParametersGiveAnSvgWithoutAQrCode() throws Exception {
    String svg =
        operator
            .perform(svgRequest(SPEC))
            .andExpect(status().isOk())
            .andExpect(
                header()
                    .string(
                        "Content-Disposition", "attachment; filename=\"craftedbyk-seed-42.svg\""))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(svg)
        .doesNotContain("<desc>")
        .doesNotContain("id=\"qr\"")
        .contains("id=\"k-mark\"")
        .contains("id=\"wordmark\"");
  }

  @Test
  void nonDeterministicSpecIsRejected() throws Exception {
    operator
        .perform(
            svgRequest(SPEC.replace("\"nonDeterministic\":false", "\"nonDeterministic\":true")))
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
                    "{\"customPuzzle\":{\"shape\":\"COASTER\",\"seed\":42},"
                        + "\"material\":\"BIRCH_PLY\",\"quantity\":2}"))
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
    shopper.perform(get("/api/ops/orders/" + orderRef)).andExpect(status().isUnauthorized());

    String body =
        operator
            .perform(get("/api/ops/orders/" + orderRef))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orderRef").value(orderRef))
            .andExpect(jsonPath("$.customerName").value("Ada Lovelace"))
            .andExpect(jsonPath("$.email").doesNotExist())
            .andExpect(jsonPath("$.addressLine").doesNotExist())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].quantity").value(2))
            .andExpect(jsonPath("$.items[0].material").value("BIRCH_PLY"))
            .andExpect(jsonPath("$.items[0].unitsPerItem").value(2))
            .andExpect(jsonPath("$.items[0].name", startsWith("Coaster set of 2, 120mm round")))
            .andExpect(jsonPath("$.items[0].params.panelShape").value("CIRCLE"))
            .andExpect(jsonPath("$.items[0].params.panelDiameter").value(120.0))
            .andExpect(jsonPath("$.items[0].params.tileRadius").value(4.0))
            .andExpect(jsonPath("$.items[0].params.frame").value(5.0))
            .andExpect(jsonPath("$.items[0].params.minPieceSize").value(4))
            .andExpect(jsonPath("$.items[0].params.maxPieceSize").value(12))
            .andExpect(jsonPath("$.items[1].unitsPerItem").value(1))
            .andExpect(jsonPath("$.items[1].params.shape").exists())
            .andExpect(jsonPath("$.items[0].refUrl", startsWith(REF_BASE)))
            .andExpect(jsonPath("$.items[1].refUrl", startsWith(REF_BASE)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String refId = JsonPath.read(body, "$.items[0].refId");
    RefIds.Ref ref = refIds.decode(refId).orElseThrow();
    assertThat(ref.spec().panelShape.name()).isEqualTo("CIRCLE");
    // The ref ID keeps the material of the order line.
    assertThat(ref.material()).isEqualTo(Material.BIRCH_PLY);
  }

  /** PLAN.md section 8.8: each catalog unit is cut with its own seed and has its own QR code. */
  @Test
  void eachCatalogUnitHasItsOwnPuzzleAndRefId() throws Exception {
    TestBrowser shopper = browser();
    shopper
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":5,\"quantity\":2}"))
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
    String body =
        operator
            .perform(get("/api/ops/orders/" + orderRef))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].name").value("Twin Coasters"))
            .andExpect(jsonPath("$.items[0].quantity").value(1))
            .andExpect(jsonPath("$.items[0].unitsPerItem").value(2))
            .andExpect(jsonPath("$.items[0].params.panelShape").value("CIRCLE"))
            .andExpect(jsonPath("$.items[1].unitsPerItem").value(2))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String first = JsonPath.read(body, "$.items[0].refId");
    String second = JsonPath.read(body, "$.items[1].refId");
    String showcase =
        JsonPath.read(
            browser()
                .perform(get("/api/products/5"))
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.refId");
    assertThat(first).isNotNull().isNotEqualTo(second).isNotEqualTo(showcase);
    assertThat(second).isNotNull().isNotEqualTo(showcase);
    assertThat(refIds.decode(first).orElseThrow().spec().panelShape.name()).isEqualTo("CIRCLE");
  }

  @Test
  void unknownAndMalformedOrderRefsAreNotFound() throws Exception {
    operator
        .perform(get("/api/ops/orders/AAAAAAAAAAAAAAAAAAAAAA"))
        .andExpect(status().isNotFound());
    operator.perform(get("/api/ops/orders/bad")).andExpect(status().isNotFound());
  }
}
