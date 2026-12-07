package com.craftedbyk.api.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** Orders from the session cart, with session rotation and owner-only details (PLAN.md sec 5.6). */
class OrderApiTest extends ApiTestBase {

  static final String CUSTOMER =
      """
      {"customerName":"Ada Lovelace","email":"ada@example.com",
       "addressLine":"1 Analytical Way","city":"London","postalCode":"N1 9GU","country":"GB"}
      """;

  private TestBrowser shopperWith(String item) throws Exception {
    TestBrowser browser = browser();
    browser
        .perform(put("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(item))
        .andExpect(status().isOk());
    return browser;
  }

  private String placeOrder(TestBrowser browser) throws Exception {
    String body =
        browser
            .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.orderRef");
  }

  @Test
  void ordersTheCartAtServerPricesAndRotatesTheSession() throws Exception {
    TestBrowser browser = shopperWith("{\"productId\":1,\"quantity\":2}");
    String before = browser.cookie(TestBrowser.SESSION);

    String ref = placeOrder(browser);

    assertThat(ref).matches("[A-Za-z0-9_-]{22}"); // 128 random bits
    String after = browser.cookie(TestBrowser.SESSION);
    assertThat(after).isNotNull().isNotEqualTo(before);
    browser.perform(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(0)));

    // The old session ID no longer works.
    TestBrowser thief = new TestBrowser(context);
    thief.setCookie(TestBrowser.SESSION, before);
    thief.perform(get("/api/orders/" + ref)).andExpect(jsonPath("$.email").doesNotExist());
  }

  @Test
  void totalIsRecomputedOnTheServer() throws Exception {
    TestBrowser browser = shopperWith("{\"productId\":1,\"quantity\":2}");
    browser
        .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
        .andExpect(jsonPath("$.totalCents").value(9800))
        .andExpect(jsonPath("$.itemCount").value(1));
  }

  @Test
  void customPuzzleIsPricedServerSide() throws Exception {
    TestBrowser browser =
        shopperWith(
            """
            {"customSpec":{"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
              "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,"minPieceSize":4,"maxPieceSize":12,
              "shape":"CIRCULAR"},"material":"WALNUT","quantity":1}
            """);
    browser
        .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCents").value(greaterThan(0)));
  }

  @Test
  void fullDetailsOnlyForTheOwningSession() throws Exception {
    TestBrowser owner = shopperWith("{\"productId\":4,\"quantity\":1}");
    String ref = placeOrder(owner);

    owner
        .perform(get("/api/orders/" + ref))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value("ada@example.com"))
        .andExpect(jsonPath("$.items", hasSize(1)))
        .andExpect(jsonPath("$.totalCents").value(2900));

    new TestBrowser(context)
        .perform(get("/api/orders/" + ref))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
        .andExpect(jsonPath("$.email").doesNotExist())
        .andExpect(jsonPath("$.customerName").doesNotExist())
        .andExpect(jsonPath("$.items").doesNotExist());

    TestBrowser otherShopper = shopperWith("{\"productId\":2,\"quantity\":1}");
    otherShopper.perform(get("/api/orders/" + ref)).andExpect(jsonPath("$.email").doesNotExist());
  }

  @Test
  void orderNeedsASession() throws Exception {
    browser()
        .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("session_required"));
  }

  @Test
  void orderNeedsANonEmptyCart() throws Exception {
    TestBrowser browser = shopperWith("{\"productId\":1,\"quantity\":1}");
    browser.perform(delete("/api/cart"));
    browser
        .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("cart_empty"));
  }

  @Test
  void orderNeedsTurnstile() throws Exception {
    TestBrowser browser = shopperWith("{\"productId\":1,\"quantity\":1}").withoutTurnstile();
    browser
        .perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(CUSTOMER))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("turnstile_failed"));
    browser.perform(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(1)));
  }

  @Test
  void rejectsInvalidEmail() throws Exception {
    shopperWith("{\"productId\":1,\"quantity\":1}")
        .perform(
            post("/api/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUSTOMER.replace("ada@example.com", "not-an-email")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void unknownOrMalformedRefIs404() throws Exception {
    TestBrowser browser = new TestBrowser(context);
    browser.perform(get("/api/orders/" + "A".repeat(22))).andExpect(status().isNotFound());
    browser.perform(get("/api/orders/1")).andExpect(status().isNotFound());
  }
}
