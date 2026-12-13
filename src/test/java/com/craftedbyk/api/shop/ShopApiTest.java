package com.craftedbyk.api.shop;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Catalog reads: seeded by Flyway, cacheable, and never set a cookie. */
class ShopApiTest extends ApiTestBase {

  @Autowired ProductRepository products;

  @Test
  void catalogIsSeededAndCacheable() throws Exception {
    new TestBrowser(context)
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(4)))
        .andExpect(jsonPath("$[0].name").value("Dragon Classic"))
        .andExpect(jsonPath("$[0].priceCents").value(greaterThan(0)))
        .andExpect(jsonPath("$[*].material", everyItem(is("BIRCH_PLY_COLORED"))))
        .andExpect(jsonPath("$[0].storefront").doesNotExist())
        .andExpect(header().string("Cache-Control", "max-age=300, public"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  /**
   * Each catalog product is a preset at a fixed difficulty, at the preset price (colored). The raw
   * generator columns of the product agree with the preset.
   */
  @ParameterizedTest
  @CsvSource({
    "1, SQUARE_LARGE, HARD, 240, 240, 1",
    "2, RECTANGLE_LARGE, EASY, 290, 240, 1",
    "4, SQUARE_SMALL, EXPERT, 142, 142, 1",
    "5, COASTER, EXPERT, 120, 120, 2"
  })
  void catalogProductsArePresets(
      long id,
      PuzzlePreset preset,
      Difficulty difficulty,
      double width,
      double height,
      int unitsPerItem)
      throws Exception {
    Product product = products.findById(id).orElseThrow();
    assertThat(product.preset()).isEqualTo(preset);
    assertThat(product.getDifficulty()).isEqualTo(difficulty);
    PuzzleSpec expected = preset.spec(difficulty, product.getSeed(), false);
    assertThat(product.toSpec()).usingRecursiveComparison().isEqualTo(expected);
    assertThat(product.getNcols()).isEqualTo(expected.ncols);
    assertThat(product.getNrows()).isEqualTo(expected.nrows);
    assertThat(product.getTileRadius()).isEqualTo(expected.tileRadius);
    assertThat(product.getFrame()).isEqualTo(expected.frame);
    assertThat(product.getFrameCorner()).isEqualTo(expected.frameCorner);
    assertThat(product.getMinPieceSize()).isEqualTo(expected.minPieceSize);
    assertThat(product.getMaxPieceSize()).isEqualTo(expected.maxPieceSize);
    assertThat(product.getShape()).isEqualTo(expected.shape.name());
    new TestBrowser(context)
        .perform(get("/api/products/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(width))
        .andExpect(jsonPath("$.heightMm").value(height))
        .andExpect(jsonPath("$.unitsPerItem").value(unitsPerItem))
        .andExpect(jsonPath("$.refId").isString())
        .andExpect(
            jsonPath("$.priceCents")
                .value(
                    new PricingService()
                        .priceCents(preset, difficulty, Material.BIRCH_PLY_COLORED)));
  }

  @Test
  void productsHaveAPreviewRefIdButNoGeneratorParameters() throws Exception {
    String body =
        new TestBrowser(context)
            .perform(get("/api/products/1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.refId").isString())
            .andExpect(jsonPath("$.pieceCount").value(greaterThan(1)))
            .andExpect(jsonPath("$.seed").doesNotExist())
            .andExpect(jsonPath("$.ncols").doesNotExist())
            .andExpect(jsonPath("$.minPieceSize").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String refId = JsonPath.read(body, "$.refId");
    new TestBrowser(context)
        .perform(get("/api/puzzle/preview/" + refId + ".png?w=480"))
        .andExpect(status().isOk());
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
