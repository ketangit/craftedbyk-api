package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import io.nayuki.qrcodegen.QrCode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class OpsSvgRendererTest {

  private static final String URL = "https://craftedbyk.com/ref?AQBUCAjYBNgEkAP4VQQMD8o";
  private static final PuzzleSpec SQUARE =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
  private static final PuzzleSpec CIRCLE =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR, PanelShape.CIRCLE, 110);

  private static String render(PuzzleSpec spec) {
    GeneratedPuzzle puzzle = new PuzzleService().generate(spec);
    return OpsSvgRenderer.render(puzzle, URL);
  }

  private static String group(String svg, String id) {
    int start = svg.indexOf("<g id=\"" + id + "\"");
    assertThat(start).as("group " + id).isGreaterThanOrEqualTo(0);
    return svg.substring(start, svg.indexOf("</g>", start) + 4);
  }

  @Test
  void hasTheThreeLayersInMillimetres() {
    GeneratedPuzzle puzzle = new PuzzleService().generate(SQUARE);
    String svg = OpsSvgRenderer.render(puzzle, URL);
    assertThat(svg).contains("width=\"108mm\"").contains("height=\"108mm\"");
    assertThat(svg).contains("<desc>" + URL + "</desc>");

    // Colored pieces: one fill for each piece, no outline (no Bark Brown layer in LightBurn).
    String pieces = group(svg, "pieces-color");
    assertThat(Pattern.compile("fill=\"#[0-9A-Fa-f]{6}\"").matcher(pieces).results().count())
        .isEqualTo(puzzle.jigsaw().npieces());
    assertThat(pieces).doesNotContain("stroke=\"#").doesNotContain("#4A3526");

    // Cut lines: exactly the non-overlapping laser output, black 0.1.
    String laser = puzzle.laserSvg();
    String laserBody = laser.substring(laser.indexOf("<defs />") + 8, laser.lastIndexOf("</svg>"));
    assertThat(svg).contains("<g id=\"cut\">" + laserBody + "</g></svg>");

    // Layer order in the file: color, QR, cut.
    assertThat(svg.indexOf("pieces-color")).isLessThan(svg.indexOf("qr-back"));
    assertThat(svg.indexOf("qr-back")).isLessThan(svg.indexOf("id=\"cut\""));
  }

  @Test
  void qrIsBlueMirroredAndCenteredOnTheSquarePanel() {
    String qr = group(render(SQUARE), "qr-back");
    // Panel center x = 54 mm: mirror about it.
    assertThat(qr).contains("transform=\"translate(108 0) scale(-1 1)\"");
    assertThat(qr).contains("fill=\"#0000FF\"");
    assertThat(OpsSvgRenderer.qrSizeMm(SQUARE)).isEqualTo(25);
    assertModulesEncode(qr, 54, 54, 25);
  }

  @Test
  void qrIsCenteredOnTheDiscAndFitsInside() {
    String svg = render(CIRCLE);
    assertThat(svg).contains("width=\"110mm\"");
    String qr = group(svg, "qr-back");
    assertThat(qr).contains("transform=\"translate(108 0) scale(-1 1)\"");
    assertModulesEncode(qr, 54, 54, 25);
  }

  @Test
  void qrShrinksOnSmallPanels() {
    PuzzleSpec small = new PuzzleSpec(1, false, 4, 4, 5, 2, 1, 2, 8, TileShape.SQUARE); // 44 mm
    assertThat(OpsSvgRenderer.qrSizeMm(small)).isEqualTo(0.4 * 44);
  }

  /**
   * Reads the module rectangles back into a grid (before the mirror transform) and compares it with
   * a new encoding of the URL. Then the engraved code, seen from the back, is the link.
   */
  private static void assertModulesEncode(String qrGroup, double cx, double cy, double size) {
    QrCode expected = QrCode.encodeText(URL, QrCode.Ecc.MEDIUM);
    int n = expected.size;
    double module = size / (n + 2 * OpsSvgRenderer.QR_QUIET_MODULES);
    double x0 = cx - size / 2 + OpsSvgRenderer.QR_QUIET_MODULES * module;
    double y0 = cy - size / 2 + OpsSvgRenderer.QR_QUIET_MODULES * module;
    boolean[][] grid = new boolean[n][n];
    Matcher m =
        Pattern.compile("M([-0-9.]+),([-0-9.]+)h([-0-9.]+)v[-0-9.]+h[-0-9.]+z").matcher(qrGroup);
    while (m.find()) {
      int x = (int) Math.round((Double.parseDouble(m.group(1)) - x0) / module);
      int y = (int) Math.round((Double.parseDouble(m.group(2)) - y0) / module);
      int w = (int) Math.round(Double.parseDouble(m.group(3)) / module);
      for (int i = 0; i < w; i++) grid[y][x + i] = true;
    }
    for (int y = 0; y < n; y++) {
      for (int x = 0; x < n; x++) {
        assertThat(grid[y][x]).as("module %d,%d", x, y).isEqualTo(expected.getModule(x, y));
      }
    }
  }
}
