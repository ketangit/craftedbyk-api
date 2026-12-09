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

/** API tests for the circular ("coaster") panel option. */
class CirclePanelApiTest extends ApiTestBase {
  private TestBrowser mvc;

  @BeforeEach
  void setup() throws Exception {
    mvc = browser();
  }

  private static final String CIRCLE =
      """
      {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
       "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR",
       "panelShape":"CIRCLE","panelDiameter":110.0}
      """;

  @Test
  void circlePanelReportsDiameterAsCanvasSize() throws Exception {
    mvc.perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(CIRCLE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(110.0))
        .andExpect(jsonPath("$.heightMm").value(110.0))
        .andExpect(jsonPath("$.priceCentsByMaterial.BIRCH_PLY").value(greaterThan(0)));
  }

  @Test
  void omittedPanelDefaultsToSquare() throws Exception {
    String square =
        """
        {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
         "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
         "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR"}
        """;
    mvc.perform(
            post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(square))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(108.0))
        .andExpect(jsonPath("$.heightMm").value(108.0));
  }
}
