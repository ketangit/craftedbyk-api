package com.craftedbyk.api.shop;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.service.PricingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Catalog reads: seeded by Flyway, cacheable, and never set a cookie. */
class ShopApiTest extends ApiTestBase {

  @Test
  void catalogIsSeededAndCacheable() throws Exception {
    new TestBrowser(context)
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(3)))
        .andExpect(jsonPath("$[0].name").value("Dragon Classic"))
        .andExpect(jsonPath("$[0].priceCents").value(greaterThan(0)))
        .andExpect(jsonPath("$[*].material", everyItem(is("BIRCH_PLY_COLORED"))))
        .andExpect(jsonPath("$[0].storefront").doesNotExist())
        .andExpect(header().string("Cache-Control", "max-age=300, public"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  /** Each catalog product is a preset at a fixed difficulty, at the preset price (colored). */
  @ParameterizedTest
  @CsvSource({"1, SQUARE_LARGE, HARD", "2, RECTANGLE_LARGE, EASY", "4, SQUARE_SMALL, EXPERT"})
  void catalogProductsArePresets(long id, PuzzlePreset preset, Difficulty difficulty)
      throws Exception {
    PuzzleSpec spec = preset.spec(difficulty, 0, false);
    new TestBrowser(context)
        .perform(get("/api/products/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ncols").value(spec.ncols))
        .andExpect(jsonPath("$.nrows").value(spec.nrows))
        .andExpect(jsonPath("$.tileRadius").value(spec.tileRadius))
        .andExpect(jsonPath("$.frame").value(spec.frame))
        .andExpect(jsonPath("$.frameCorner").value(spec.frameCorner))
        .andExpect(jsonPath("$.minPieceSize").value(spec.minPieceSize))
        .andExpect(jsonPath("$.maxPieceSize").value(spec.maxPieceSize))
        .andExpect(
            jsonPath("$.priceCents")
                .value(
                    new PricingService()
                        .priceCents(preset, difficulty, Material.BIRCH_PLY_COLORED)));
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
