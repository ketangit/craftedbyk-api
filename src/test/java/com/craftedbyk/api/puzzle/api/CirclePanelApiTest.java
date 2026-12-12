package com.craftedbyk.api.puzzle.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** API tests for the coaster preset (a round panel, sold as a set of 2). */
class CirclePanelApiTest extends ApiTestBase {
  private TestBrowser mvc;

  @BeforeEach
  void setup() throws Exception {
    mvc = browser();
  }

  private static final String COASTER =
      """
      {"shape":"COASTER","seed":42,"nonDeterministic":false}
      """;

  @Test
  void coasterIsAnExpertSetOfTwoAt120mm() throws Exception {
    mvc.perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(COASTER))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shape").value("COASTER"))
        .andExpect(jsonPath("$.size").doesNotExist())
        .andExpect(jsonPath("$.difficulty").value("EXPERT"))
        .andExpect(jsonPath("$.widthMm").value(120.0))
        .andExpect(jsonPath("$.heightMm").value(120.0))
        .andExpect(jsonPath("$.unitsPerItem").value(2))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY_COLORED").value(1800))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY").value(1100));
  }

  @Test
  void coasterPieceCountIsTheCountAfterTheTrimToTheDisc() throws Exception {
    GeneratedPuzzle puzzle =
        new PuzzleService().generate(PuzzlePreset.COASTER.spec(Difficulty.EXPERT, 42, false));
    mvc.perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(COASTER))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pieceCount").value(puzzle.pieceCount()));
  }

  @Test
  void coasterHasOnlyExpert() throws Exception {
    mvc.perform(
            post("/api/puzzle/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(COASTER.replace("{", "{\"difficulty\":\"EASY\",")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("difficulty_not_available"));
    mvc.perform(
            post("/api/puzzle/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(COASTER.replace("{", "{\"difficulty\":\"EXPERT\",")))
        .andExpect(status().isOk());
  }

  @Test
  void coasterHasNoSize() throws Exception {
    mvc.perform(
            post("/api/puzzle/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(COASTER.replace("{", "{\"size\":\"LARGE\",")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("unknown_preset"));
  }
}
