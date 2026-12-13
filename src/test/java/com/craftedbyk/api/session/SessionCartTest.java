package com.craftedbyk.api.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.craftedbyk.api.cart.CartService;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Cookie sessions and the server cart (PLAN.md sec 5.6). */
class SessionCartTest extends ApiTestBase {

  static final String PRODUCT_1 = "{\"productId\":1,\"quantity\":2}";
  static final String CUSTOM =
      """
      {"customPuzzle":{"shape":"SQUARE","size":"SMALL","difficulty":"EASY","seed":42,
        "nonDeterministic":false},"material":"BIRCH_PLY_COLORED","quantity":1}
      """;

  @Autowired JdbcClient jdbc;

  private String setCookieFor(String name, List<String> headers) {
    return headers.stream().filter(h -> h.startsWith(name + "=")).findFirst().orElse(null);
  }

  @Test
  void readingTheCartCreatesNoSession() throws Exception {
    TestBrowser browser = browser();
    browser
        .perform(get("/api/cart"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(0)))
        .andExpect(header().string("Cache-Control", "private, no-store"))
        .andExpect(header().doesNotExist("Set-Cookie"));
    assertThat(browser.cookie(TestBrowser.SESSION)).isNull();
  }

  @Test
  void firstCartWriteCreatesAHostOnlyHttpOnlySession() throws Exception {
    TestBrowser browser = browser();
    List<String> setCookies =
        browser
            .perform(
                put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "private, no-store"))
            .andExpect(jsonPath("$.items", hasSize(2))) // one line for each unit
            .andExpect(jsonPath("$.itemCount").value(2))
            .andExpect(jsonPath("$.subtotalCents").value(7000))
            .andReturn()
            .getResponse()
            .getHeaders("Set-Cookie");
    String cookie = setCookieFor(TestBrowser.SESSION, setCookies);
    assertThat(cookie).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/");
    assertThat(cookie).doesNotContain("Domain=");
    String value = browser.cookie(TestBrowser.SESSION);
    assertThat(value).matches("[A-Za-z0-9_-]{43}"); // 256 bits

    // Second write reuses the session: no new cookie.
    browser
        .perform(put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(CUSTOM))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("Set-Cookie"))
        .andExpect(jsonPath("$.items", hasSize(3)));
  }

  @Test
  void onlyTheHashOfTheSessionIdIsStored() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    String raw = browser.cookie(TestBrowser.SESSION);
    byte[] expected = SessionService.hash(raw);
    Integer byHash =
        jdbc.sql("select count(*) from web_session where id_hash = ?")
            .param(expected)
            .query(Integer.class)
            .single();
    assertThat(byHash).isEqualTo(1);
    List<String> stored =
        jdbc.sql("select id_hash from web_session")
            .query((rs, n) -> HexFormat.of().formatHex(rs.getBytes(1)))
            .list();
    assertThat(stored).allSatisfy(h -> assertThat(h).hasSize(64).doesNotContain(raw));
  }

  @Test
  void unknownCookieIsClearedAndGivesAnEmptyCart() throws Exception {
    TestBrowser browser = browser();
    browser.setCookie(TestBrowser.SESSION, "A".repeat(43));
    String cleared =
        browser
            .perform(get("/api/cart"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)))
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");
    assertThat(cleared).startsWith(TestBrowser.SESSION + "=;").contains("Max-Age=0");
    assertThat(browser.cookie(TestBrowser.SESSION)).isNull();
  }

  @Test
  void idleSessionExpires() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    byte[] hash = SessionService.hash(browser.cookie(TestBrowser.SESSION));
    jdbc.sql("update web_session set last_seen_at = ? where id_hash = ?")
        .param(Timestamp.from(Instant.now().minus(Duration.ofDays(8))))
        .param(hash)
        .update();
    browser
        .perform(get("/api/cart"))
        .andExpect(jsonPath("$.items", hasSize(0)))
        .andExpect(
            header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
    assertThat(
            jdbc.sql("select count(*) from web_session where id_hash = ?")
                .param(hash)
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void absoluteLifetimeIsCapped() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    byte[] hash = SessionService.hash(browser.cookie(TestBrowser.SESSION));
    jdbc.sql("update web_session set expires_at = ? where id_hash = ?")
        .param(Timestamp.from(Instant.now().minusSeconds(1)))
        .param(hash)
        .update();
    browser.perform(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(0)));
    assertThat(browser.cookie(TestBrowser.SESSION)).isNull();
  }

  @Test
  void cartLinesCanBeUpdatedAndRemovedByKey() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    String body =
        browser
            .perform(put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(CUSTOM))
            .andExpect(jsonPath("$.items[2].kind").value("custom"))
            .andExpect(jsonPath("$.items[2].pieceCount").value(greaterThan(0)))
            .andExpect(jsonPath("$.items[2].unitPriceCents").value(1800))
            .andExpect(jsonPath("$.items[2].unitsPerItem").value(1))
            .andExpect(jsonPath("$.items[2].customPuzzle.shape").value("SQUARE"))
            .andExpect(jsonPath("$.items[2].customPuzzle.seed").value(42.0))
            .andExpect(jsonPath("$.items[2].customPuzzle.ncols").doesNotExist())
            .andExpect(jsonPath("$.items[2].refId").isString())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String customKey =
        body.replaceAll("(?s).*\"key\":\"([0-9a-f]{32})\",\"kind\":\"custom\".*", "$1");

    browser
        .perform(
            patch("/api/cart/items/" + customKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":3}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.itemCount").value(5));
    browser
        .perform(delete("/api/cart/items/" + customKey))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(2)));
    browser.perform(delete("/api/cart/items/" + customKey)).andExpect(status().isNotFound());
    browser.perform(delete("/api/cart")).andExpect(jsonPath("$.items", hasSize(0)));
  }

  @Test
  void puttingTheSameCustomPuzzleSetsItsQuantity() throws Exception {
    TestBrowser browser = browser();
    browser.perform(put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(CUSTOM));
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUSTOM.replace("\"quantity\":1", "\"quantity\":5")))
        .andExpect(jsonPath("$.items", hasSize(1)))
        .andExpect(jsonPath("$.itemCount").value(5));
  }

  /** PLAN.md section 8.8: each catalog unit is its own line with its own random seed. */
  @Test
  void eachCatalogUnitIsAUniquePuzzle() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    String body =
        browser
            .perform(
                put("/api/cart/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"productId\":1,\"quantity\":1}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(3)))
            .andExpect(jsonPath("$.itemCount").value(3))
            .andExpect(jsonPath("$.subtotalCents").value(10500))
            .andExpect(jsonPath("$.items[*].kind", everyItem(is("product"))))
            .andExpect(jsonPath("$.items[*].name", everyItem(is("Dragon Classic"))))
            .andExpect(jsonPath("$.items[*].quantity", everyItem(is(1))))
            .andExpect(jsonPath("$.items[*].customPuzzle.shape", everyItem(is("SQUARE"))))
            .andExpect(jsonPath("$.items[*].customPuzzle.size", everyItem(is("LARGE"))))
            .andExpect(jsonPath("$.items[*].customPuzzle.difficulty", everyItem(is("HARD"))))
            .andExpect(jsonPath("$.items[*].customPuzzle.ncols").isEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<Double> seeds = JsonPath.read(body, "$.items[*].customPuzzle.seed");
    List<String> refIds = JsonPath.read(body, "$.items[*].refId");
    assertThat(seeds).doesNotHaveDuplicates().allMatch(RefIds::isSeed);
    assertThat(refIds).doesNotHaveDuplicates().doesNotContainNull();

    String key = JsonPath.read(body, "$.items[0].key");
    browser
        .perform(
            patch("/api/cart/items/" + key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":2}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("quantity_fixed"));
    browser
        .perform(
            patch("/api/cart/items/" + key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":0}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(2)));
  }

  @Test
  void twinCoastersAreASetOfTwoWithOneSeed() throws Exception {
    browser()
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":5,\"quantity\":1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(1)))
        .andExpect(jsonPath("$.items[0].name").value("Twin Coasters"))
        .andExpect(jsonPath("$.items[0].unitsPerItem").value(2))
        .andExpect(jsonPath("$.items[0].unitPriceCents").value(1800))
        .andExpect(jsonPath("$.items[0].customPuzzle.shape").value("COASTER"))
        .andExpect(jsonPath("$.items[0].customPuzzle.difficulty").value("EXPERT"));
  }

  @Test
  void tooManyCatalogUnitsFillTheCart() throws Exception {
    TestBrowser browser = browser();
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":5,\"quantity\":" + (CartService.MAX_LINES + 1) + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("cart_full"));
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":5,\"quantity\":" + CartService.MAX_LINES + "}"))
        .andExpect(status().isOk());
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":5,\"quantity\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("cart_full"));
  }

  @Test
  void invalidItemIsRejectedWithoutCreatingASession() throws Exception {
    TestBrowser browser = browser();
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":999,\"quantity\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_product"))
        .andExpect(header().doesNotExist("Set-Cookie"));
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUSTOM.replace("\"nonDeterministic\":false", "\"nonDeterministic\":true")))
        .andExpect(status().isBadRequest());
    browser
        .perform(
            put("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUSTOM.replace("BIRCH_PLY_COLORED", "WALNUT")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_material"));
    assertThat(browser.cookie(TestBrowser.SESSION)).isNull();
  }

  @Test
  void sessionWritesFromAToolSubdomainAreRejected() throws Exception {
    TestBrowser browser = browser();
    browser.perform(
        put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(PRODUCT_1));
    browser
        .origin("https://layerframe.craftedbyk.com")
        .perform(delete("/api/cart"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("origin_not_allowed"));
  }
}
