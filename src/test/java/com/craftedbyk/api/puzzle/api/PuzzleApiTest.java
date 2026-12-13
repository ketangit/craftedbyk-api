package com.craftedbyk.api.puzzle.api;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class PuzzleApiTest extends ApiTestBase {
  private TestBrowser mvc;

  @BeforeEach
  void setup() throws Exception {
    mvc = browser();
  }

  private static final String SQUARE_LARGE_HARD =
      """
      {"shape":"SQUARE","size":"LARGE","difficulty":"HARD","seed":4242,"nonDeterministic":false}
      """;

  private ResultActions generate(String body) throws Exception {
    return mvc.perform(
        post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @Test
  void generateReturnsPresetSizesPricesAndRefIdButNoGeometryOrParameters() throws Exception {
    generate(SQUARE_LARGE_HARD)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shape").value("SQUARE"))
        .andExpect(jsonPath("$.size").value("LARGE"))
        .andExpect(jsonPath("$.difficulty").value("HARD"))
        .andExpect(jsonPath("$.seedUsed").value(4242.0))
        .andExpect(jsonPath("$.widthMm").value(240.0))
        .andExpect(jsonPath("$.heightMm").value(240.0))
        .andExpect(jsonPath("$.pieceCount").isNumber())
        .andExpect(jsonPath("$.unitsPerItem").value(1))
        .andExpect(jsonPath("$.refId").isString())
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY_COLORED").value(3500))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY").value(2800))
        .andExpect(jsonPath("$.priceCentsByMaterial.WALNUT").doesNotExist())
        .andExpect(jsonPath("$.piecePaths").doesNotExist())
        .andExpect(jsonPath("$.framePath").doesNotExist())
        .andExpect(jsonPath("$.ncols").doesNotExist())
        .andExpect(jsonPath("$.minPieceSize").doesNotExist());
  }

  @Test
  void rectangleLargeIs290By240() throws Exception {
    generate(SQUARE_LARGE_HARD.replace("SQUARE", "RECTANGLE").replace("HARD", "EXPERT"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(290.0))
        .andExpect(jsonPath("$.heightMm").value(240.0))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY_COLORED").value(4500))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY").value(3800));
  }

  @Test
  void valuesAreCaseInsensitive() throws Exception {
    generate(
            """
            {"shape":"square","size":"small","difficulty":"easy","seed":7}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shape").value("SQUARE"))
        .andExpect(jsonPath("$.widthMm").value(142.0))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY_COLORED").value(1800));
  }

  @Test
  void sameChoiceGivesTheSamePuzzle() throws Exception {
    String a = generate(SQUARE_LARGE_HARD).andReturn().getResponse().getContentAsString();
    String b = generate(SQUARE_LARGE_HARD).andReturn().getResponse().getContentAsString();
    Assertions.assertEquals(a, b);
  }

  @Test
  void nonDeterministicModeDrawsAFreshSeed() throws Exception {
    String nd =
        SQUARE_LARGE_HARD.replace("\"nonDeterministic\":false", "\"nonDeterministic\":true");
    generate(nd).andExpect(status().isOk()).andExpect(jsonPath("$.seedUsed").exists());
  }

  /** The ref ID keeps the seed as an unsigned 32-bit number. */
  @ParameterizedTest
  @ValueSource(strings = {"-1", "1.5", "4294967296", "1e300"})
  void aSeedThatTheRefIdCannotKeepIsRejected(String seed) throws Exception {
    generate(
            "{\"shape\":\"SQUARE\",\"size\":\"SMALL\",\"difficulty\":\"EASY\",\"seed\":"
                + seed
                + "}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("invalid_seed"));
  }

  @Test
  void theRefIdIs26Characters() throws Exception {
    generate(
            """
            {"shape":"SQUARE","size":"SMALL","difficulty":"EASY","seed":4294967295}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refId", matchesPattern("^[A-Z2-7]{26}$")));
  }

  @Test
  void aSeedIsNeededUnlessTheApiDrawsOne() throws Exception {
    generate(
            """
            {"shape":"SQUARE","size":"SMALL","difficulty":"EASY"}
            """)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("invalid_seed"));
    generate(
            """
            {"shape":"SQUARE","size":"SMALL","difficulty":"EASY","nonDeterministic":true}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.seedUsed").isNumber());
  }

  @Test
  void rawGeneratorParametersAreRefused() throws Exception {
    // The public API takes only presets. Raw parameters are for /api/ops/* only.
    generate(
            """
            {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
             "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
             "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR"}
            """)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_preset"));
  }

  @Test
  void unknownShapeOrSizeIsRefusedWithoutEcho() throws Exception {
    generate(SQUARE_LARGE_HARD.replace("SQUARE", "HEXAGON<script>"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_preset"));
    generate(SQUARE_LARGE_HARD.replace("\"size\":\"LARGE\",", ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_preset"));
    // There is no Small rectangle.
    generate(SQUARE_LARGE_HARD.replace("SQUARE", "RECTANGLE").replace("LARGE", "SMALL"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_preset"));
  }

  @Test
  void unknownOrMissingDifficultyIsRefused() throws Exception {
    generate(SQUARE_LARGE_HARD.replace("HARD", "MEDIUM"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("difficulty_not_available"));
    generate(SQUARE_LARGE_HARD.replace("\"difficulty\":\"HARD\",", ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("difficulty_not_available"));
  }

  @Test
  void publicSvgExportIsGone() throws Exception {
    // Shoppers cannot download cut files. The laser operator uses /api/ops (OpsApiTest).
    mvc.perform(
            post("/api/puzzle/export?mode=NON_OVERLAP")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SQUARE_LARGE_HARD))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("forbidden"));
  }

  @Test
  void generateWithoutCsrfTokenIsRejected() throws Exception {
    new TestBrowser(context)
        .perform(
            post("/api/puzzle/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SQUARE_LARGE_HARD))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("csrf"));
  }
}
