package com.craftedbyk.api.puzzle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class PreviewApiTest extends ApiTestBase {

  private static final String VALID =
      """
      {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,
       "tileRadius":6.0,"frame":6.0,"frameCorner":4.0,
       "minPieceSize":4,"maxPieceSize":12,"shape":"CIRCULAR",
       "panelShape":"CIRCLE","panelDiameter":110}
      """;

  private TestBrowser mvc;

  @BeforeEach
  void setup() throws Exception {
    mvc = browser();
  }

  private String refId() throws Exception {
    String body =
        mvc.perform(
                post("/api/puzzle/generate").contentType(MediaType.APPLICATION_JSON).content(VALID))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.refId");
  }

  @Test
  void previewIsACacheablePngWithoutCookies() throws Exception {
    MockHttpServletResponse res =
        mvc.perform(get("/api/puzzle/preview/" + refId() + ".png?w=480"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/png"))
            .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
            .andExpect(header().doesNotExist("Set-Cookie"))
            .andReturn()
            .getResponse();
    BufferedImage img = ImageIO.read(new ByteArrayInputStream(res.getContentAsByteArray()));
    assertThat(img.getWidth()).isEqualTo(480);
    assertThat(img.getHeight()).isEqualTo(480);
  }

  @Test
  void defaultWidthIs1200() throws Exception {
    byte[] png =
        mvc.perform(get("/api/puzzle/preview/" + refId() + ".png"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(1200);
  }

  @Test
  void otherWidthsAndBadIdsAre400() throws Exception {
    mvc.perform(get("/api/puzzle/preview/" + refId() + ".png?w=2000"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("width_not_allowed"));
    mvc.perform(get("/api/puzzle/preview/AQCkQhQU2ATYBJAD-FUEMjze.png"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("invalid_ref"));
    mvc.perform(get("/api/puzzle/ref/not-a-ref-id"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("invalid_ref"));
  }

  @Test
  void refInfoHasSizesButNoGeometryOrParameters() throws Exception {
    mvc.perform(get("/api/puzzle/ref/" + refId()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.widthMm").value(110.0))
        .andExpect(jsonPath("$.heightMm").value(110.0))
        .andExpect(jsonPath("$.panelShape").value("CIRCLE"))
        .andExpect(jsonPath("$.pieceCount").isNumber())
        .andExpect(jsonPath("$.piecePaths").doesNotExist())
        .andExpect(jsonPath("$.seed").doesNotExist());
  }
}
