package com.craftedbyk.api.shop;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.Test;

/** Catalog reads: seeded by Flyway, cacheable, and never set a cookie. */
class ShopApiTest extends ApiTestBase {

  @Test
  void catalogIsSeededAndCacheable() throws Exception {
    new TestBrowser(context)
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(4)))
        .andExpect(jsonPath("$[0].name").value("Dragon Classic"))
        .andExpect(jsonPath("$[0].priceCents").value(greaterThan(0)))
        .andExpect(jsonPath("$[0].storefront").doesNotExist())
        .andExpect(header().string("Cache-Control", "max-age=300, public"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  @Test
  void productReadWithoutOriginWorks() throws Exception {
    new TestBrowser(context)
        .origin(null)
        .perform(get("/api/products/4"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slug").value("pocket-fractal"));
  }

  @Test
  void unknownProductIs404() throws Exception {
    new TestBrowser(context)
        .perform(get("/api/products/999"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("product_not_found"));
  }
}
