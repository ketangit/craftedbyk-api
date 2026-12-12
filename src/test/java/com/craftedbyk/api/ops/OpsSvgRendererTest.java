package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.ref.RefIdProperties;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import io.nayuki.qrcodegen.QrCode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class OpsSvgRendererTest {

  private static final String URL = "https://craftedbyk.com/ref?AQBUCAjYBNgEkAP4VQQMD8o";

  /** 170 x 170 mm: 13 x 13 tiles of 12 mm and a 7 mm frame. The golden test file. */
  static final PuzzleSpec SQUARE_170 =
      new PuzzleSpec(42, false, 13, 13, 6, 7, 4, 4, 12, TileShape.CIRCULAR);

  private static final PuzzleSpec SQUARE_108 =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
  private static final PuzzleSpec CIRCLE_110 =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR, PanelShape.CIRCLE, 110);

  private static final String GOLDEN = "src/test/resources/golden-ops-laser-170mm.svg";

  private static String render(PuzzleSpec spec, String url) {
    return OpsSvgRenderer.render(new PuzzleService().generate(spec), url);
  }

  /** The URL with a ref ID made with the public test key (the same key as the API tests). */
  private static String testRefUrl(PuzzleSpec spec) {
    String key =
        Base64.getEncoder()
            .encodeToString("craftedbyk-local-test-refid-key!".getBytes(StandardCharsets.US_ASCII));
    RefIds ids = new RefIds(new RefIdProperties(Map.of(1, key)));
    return "https://craftedbyk.com/ref?" + ids.encode(spec);
  }

  /** The text of a group up to its matching end tag. */
  private static String group(String svg, String id) {
    int start = svg.indexOf("<g id=\"" + id + "\"");
    assertThat(start).as("group " + id).isGreaterThanOrEqualTo(0);
    int depth = 0;
    int i = start;
    while (true) {
      int open = svg.indexOf("<g", i + 1);
      int close = svg.indexOf("</g>", i + 1);
      if (open >= 0 && open < close) {
        depth++;
        i = open;
      } else if (depth == 0) {
        return svg.substring(start, close + 4);
      } else {
        depth--;
        i = close;
      }
    }
  }

  @Test
  void matchesTheGoldenTestFile() throws Exception {
    String svg = render(SQUARE_170, testRefUrl(SQUARE_170));
    if (Boolean.getBoolean("golden.write")) {
      Files.writeString(Path.of(GOLDEN), svg, StandardCharsets.UTF_8);
    }
    assertThat(svg).isEqualTo(Files.readString(Path.of(GOLDEN), StandardCharsets.UTF_8));
  }

  @Test
  void twoPartsSideBySideFourMillimetresApart() {
    GeneratedPuzzle puzzle = new PuzzleService().generate(SQUARE_170);
    String svg = OpsSvgRenderer.render(puzzle, URL);
    assertThat(svg)
        .contains("width=\"344mm\"")
        .contains("height=\"170mm\"")
        .contains("viewBox=\"0 0 344 170\"")
        .contains("<desc>" + URL + "</desc>");

    // Bottom part: the panel outline as a cut, at the original position.
    assertThat(group(svg, "bottom-cut"))
        .contains("stroke=\"black\" stroke-width=\"0.1\"")
        .contains("d=\"" + puzzle.framePath() + "\"");

    // Top part: moved right by 170 + 4 mm, with the colors and exactly the laser output.
    String top = group(svg, "top-part");
    assertThat(top).startsWith("<g id=\"top-part\" transform=\"translate(174 0)\">");
    String pieces = group(svg, "pieces-color");
    assertThat(Pattern.compile("fill=\"#[0-9A-Fa-f]{6}\"").matcher(pieces).results().count())
        .isEqualTo(puzzle.jigsaw().npieces());
    assertThat(pieces).doesNotContain("stroke=\"#").doesNotContain("#4A3526");
    String laser = puzzle.laserSvg();
    String laserBody = laser.substring(laser.indexOf("<defs />") + 8, laser.lastIndexOf("</svg>"));
    assertThat(group(svg, "cut")).isEqualTo("<g id=\"cut\">" + laserBody + "</g>");

    // Nothing is mirrored any more, and the old back-side QR group is gone.
    assertThat(svg).doesNotContain("scale(-1").doesNotContain("qr-back");
  }

  @Test
  void engravingIsBlueFilledAndHasTheThreeItemsInOrder() {
    String engrave = group(render(SQUARE_170, URL), "bottom-engrave");
    assertThat(engrave).startsWith("<g id=\"bottom-engrave\" fill=\"#0000FF\" stroke=\"none\">");
    assertThat(engrave.indexOf("id=\"qr\"")).isLessThan(engrave.indexOf("id=\"k-mark\""));
    assertThat(engrave.indexOf("id=\"k-mark\"")).isLessThan(engrave.indexOf("id=\"wordmark\""));
    // Only the engrave color: no brand fill colors reach LightBurn.
    assertThat(engrave)
        .doesNotContain("#C4552F")
        .doesNotContain("#3B2418")
        .doesNotContain("style=");
    // The text keeps its letter holes open.
    assertThat(engrave).contains("fill-rule=\"evenodd\"");
  }

  @Test
  void fixedSizesCenteredWithEqualGapsOnA170mmPart() {
    OpsSvgRenderer.Part part = new OpsSvgRenderer.Part(0, 0, 170, 170, false);
    OpsSvgRenderer.Layout l = OpsSvgRenderer.layout(part);
    assertThat(l.scale()).isEqualTo(1);
    double qrBottom = l.qrTop() + OpsSvgRenderer.QR_MM;
    double kBottom = l.kTop() + OpsSvgRenderer.K_MARK_HEIGHT_MM;
    assertThat(l.kTop() - qrBottom).isCloseTo(10, within());
    assertThat(l.wordTop() - kBottom).isCloseTo(10, within());
    double bottom = l.wordTop() + OpsSvgRenderer.wordmarkHeightMm();
    // Centered top to bottom.
    assertThat(l.qrTop()).isCloseTo(170 - bottom, within());
    assertThat(l.height()).isCloseTo(bottom - l.qrTop(), within());
    assertThat(OpsSvgRenderer.kMarkWidthMm()).isBetween(30.0, 40.0);
    // The text craftedbyk.com from resources/craftedbyk.svg, at its own size.
    assertThat(OpsSvgRenderer.wordmarkWidthMm())
        .isCloseTo(84.808, org.assertj.core.data.Offset.offset(0.01));
    assertThat(OpsSvgRenderer.wordmarkHeightMm()).isBetween(10.0, 11.0);
  }

  @Test
  void qrCodeIsTheLinkNotMirroredAndCentered() {
    String svg = render(SQUARE_170, URL);
    OpsSvgRenderer.Layout l = OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 170, 170, false));
    String qr = group(svg, "bottom-engrave");
    assertModulesEncode(qr, 85 - 24, l.qrTop(), 48);
  }

  @Test
  void smallPartsShrinkTheEngravingButNotTheQrBelow25mm() {
    OpsSvgRenderer.Layout mid =
        OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 108, 108, false));
    assertThat(mid.scale()).isLessThan(1);
    assertThat(mid.height()).isCloseTo(108 - 20, within());
    assertThat(mid.scale() * OpsSvgRenderer.QR_MM).isGreaterThanOrEqualTo(25);

    OpsSvgRenderer.Layout tiny =
        OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 44, 44, false));
    assertThat(tiny.scale() * OpsSvgRenderer.QR_MM).isCloseTo(25, within());
  }

  @Test
  void roundPanelsUseTheCircleOutlineAndTheSquareInsideIt() {
    GeneratedPuzzle puzzle = new PuzzleService().generate(CIRCLE_110);
    String svg = OpsSvgRenderer.render(puzzle, URL);
    assertThat(group(svg, "bottom-cut")).contains("d=\"" + puzzle.framePath() + "\"");
    OpsSvgRenderer.Layout l = OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 110, 110, true));
    assertThat(l.height()).isLessThanOrEqualTo(110 / Math.sqrt(2) + 1e-9);
    assertThat(render(SQUARE_108, URL)).contains("width=\"220mm\"");
  }

  private static org.assertj.core.data.Offset<Double> within() {
    return org.assertj.core.data.Offset.offset(1e-6);
  }

  /** Reads the QR module rectangles back into a grid and compares it with the URL's code. */
  private static void assertModulesEncode(String group, double x0, double y0, double size) {
    QrCode expected = QrCode.encodeText(URL, QrCode.Ecc.MEDIUM);
    int n = expected.size;
    double module = size / n;
    boolean[][] grid = new boolean[n][n];
    Matcher m =
        Pattern.compile("M([-0-9.]+),([-0-9.]+)h([-0-9.]+)v[-0-9.]+h[-0-9.]+z").matcher(group);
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
