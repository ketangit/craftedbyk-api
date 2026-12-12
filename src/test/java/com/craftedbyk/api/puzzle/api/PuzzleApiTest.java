package com.craftedbyk.api.puzzle.api;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class PuzzleApiTest extends ApiTestBase {
  private TestBrowser mvc;

  @BeforeEach
  void setup() throws Exception {
    mvc = browser();
  }

  private static final String VALID =
      """
      {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
       "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR"}
      """;

  @Test
  void generateReturnsSizesRefIdAndQuotesButNoGeometry() throws Exception {
    mvc.perform(post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(VALID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.seedUsed").value(42.0))
        .andExpect(jsonPath("$.pieceCount").value(5))
        .andExpect(jsonPath("$.widthMm").value(108.0))
        .andExpect(jsonPath("$.heightMm").value(108.0))
        .andExpect(jsonPath("$.refId").isString())
        .andExpect(jsonPath("$.piecePaths").doesNotExist())
        .andExpect(jsonPath("$.framePath").doesNotExist())
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY").value(greaterThan(0)));
  }

  @Test
  void nonDeterministicModeDrawsAFreshSeed() throws Exception {
    String nd = VALID.replace("\"nonDeterministic\":false", "\"nonDeterministic\":true");
    mvc.perform(post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(nd))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.seedUsed").exists());
  }

  @Test
  void publicSvgExportIsGone() throws Exception {
    // Shoppers cannot download cut files. The laser operator uses /api/ops (OpsApiTest).
    mvc.perform(
            post("/api/puzzle/export?mode=NON_OVERLAP")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("forbidden"));
  }

  @Test
  void pieceWidthIsEquivalentToTwiceTheTileRadius() throws Exception {
    // pieceWidth:12 must produce exactly the same puzzle as tileRadius:6.
    String withPieceWidth = VALID.replace("\"tileRadius\":6.0", "\"pieceWidth\":12.0");
    String expected =
        mvc.perform(
                post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(VALID))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String actual =
        mvc.perform(
                post("/api/puzzle/generate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(withPieceWidth))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    mvc.perform(
            post("/api/puzzle/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(withPieceWidth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(108.0))
        .andExpect(jsonPath("$.heightMm").value(108.0));
  }

  @Test
  void pieceWidthTakesPrecedenceOverTileRadius() throws Exception {
    // Both present: pieceWidth wins. tileRadius:6 alone would give 108 mm;
    // pieceWidth:10 (radius 5) gives 8*10 + 12 = 92 mm.
    String both = VALID.replace("\"tileRadius\":6.0", "\"tileRadius\":6.0,\"pieceWidth\":10.0");
    mvc.perform(post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(both))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(92.0))
        .andExpect(jsonPath("$.heightMm").value(92.0));
  }

  @Test
  void rejectsMissingTileSize() throws Exception {
    // Neither tileRadius nor pieceWidth: tileRadius defaults to 0 -> 400.
    String none = VALID.replace("\"tileRadius\":6.0,", "");
    mvc.perform(post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(none))
        .andExpect(status().isBadRequest());
  }

  @Test
  void rejectsInvalidGridSize() throws Exception {
    String invalid = VALID.replace("\"ncols\":8", "\"ncols\":1");
    mvc.perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(invalid))
        .andExpect(status().isBadRequest());
  }

  @Test
  void generateWithoutCsrfTokenIsRejected() throws Exception {
    new TestBrowser(context)
        .perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(VALID))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("csrf"));
  }
}
