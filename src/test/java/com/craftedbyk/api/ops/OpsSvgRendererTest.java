package com.craftedbyk.api.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.ref.RefIdProperties;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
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

  /** A link of the real form: base URL and 26 characters. */
  private static final String URL = "HTTPS://CRAFTEDBYK.COM/R/ABCDEFGHIJKLMNOPQRSTUVWXYZ";

  /** The golden test file: Square Medium (168 mm), Expert, seed 42, colored pieces. */
  static final PuzzleSpec GOLDEN_SPEC =
      PuzzlePreset.SQUARE_MEDIUM.spec(Difficulty.EXPERT, 42, false);

  /** 170 x 170 mm: 13 x 13 tiles of 12 mm and a 7 mm frame. */
  static final PuzzleSpec SQUARE_170 =
      new PuzzleSpec(42, false, 13, 13, 6, 7, 4, 4, 12, TileShape.CIRCULAR);

  private static final PuzzleSpec SQUARE_108 =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
  private static final PuzzleSpec CIRCLE_110 =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR, PanelShape.CIRCLE, 110);

  private static final String GOLDEN = "src/test/resources/golden-ops-laser-square-medium.svg";

  private static String render(PuzzleSpec spec, String url) {
    return OpsSvgRenderer.render(new PuzzleService().generate(spec), url);
  }

  private static final RefIds IDS =
      new RefIds(
          new RefIdProperties(
              Map.of(
                  1,
                  Base64.getEncoder()
                      .encodeToString(
                          "craftedbyk-local-test-refid-key!"
                              .getBytes(StandardCharsets.US_ASCII)))));

  /** The link with a ref ID made with the public test key (the same key as the API tests). */
  private static String testRefUrl(PuzzleSpec spec) {
    return "HTTPS://CRAFTEDBYK.COM/R/" + IDS.encode(spec, Material.BIRCH_PLY_COLORED).orElseThrow();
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
    String svg = render(GOLDEN_SPEC, testRefUrl(GOLDEN_SPEC));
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
    assertModulesEncode(qr, URL, 85 - 24, l.qrTop(), 48);
  }

  /** The engraved modules, drawn as an image, read back with ZXing: the phone sees the link. */
  @Test
  void zxingReadsTheEngravedLinkBack() throws Exception {
    String url = testRefUrl(GOLDEN_SPEC);
    String svg = render(GOLDEN_SPEC, url);
    OpsSvgRenderer.Layout l = OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 168, 168, false));
    boolean[][] grid =
        assertModulesEncode(group(svg, "bottom-engrave"), url, 84 - 24, l.qrTop(), 48);
    assertThat(decodeWithZxing(grid)).isEqualTo(url);
  }

  /** Every preset, difficulty and material, at the lowest and highest seeds, fits version 4-Q. */
  @Test
  void everyPresetLinkIsQrVersion4LevelQ() {
    for (PuzzlePreset p : PuzzlePreset.values()) {
      for (Difficulty d : Difficulty.values()) {
        if (!p.allows(d)) continue;
        for (Material m : Material.values()) {
          for (double seed : new double[] {0, 99_999_999, RefIds.MAX_SEED}) {
            String url =
                "HTTPS://CRAFTEDBYK.COM/R/" + IDS.encode(p.spec(d, seed, false), m).orElseThrow();
            assertThat(url).hasSize(51);
            QrCode qr = OpsSvgRenderer.qrCode(url);
            assertThat(qr.version).isEqualTo(4);
            assertThat(qr.size).isEqualTo(33);
            assertThat(qr.errorCorrectionLevel).isEqualTo(QrCode.Ecc.QUARTILE);
          }
        }
      }
    }
  }

  @Test
  void aLowerCaseOrLongerLinkDoesNotFitVersion4() {
    assertThatThrownBy(() -> OpsSvgRenderer.qrCode(URL.toLowerCase()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> OpsSvgRenderer.qrCode(URL + "A".repeat(20)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void withoutARefIdTheBottomPartHasNoQrCode() {
    String svg = render(SQUARE_170, null);
    assertThat(svg).doesNotContain("<desc>").doesNotContain("id=\"qr\"");
    String engrave = group(svg, "bottom-engrave");
    assertThat(engrave).contains("id=\"k-mark\"").contains("id=\"wordmark\"");
    // The K mark and the text stay centered top to bottom.
    OpsSvgRenderer.Layout l =
        OpsSvgRenderer.layout(new OpsSvgRenderer.Part(0, 0, 170, 170, false), false);
    assertThat(l.kTop()).isCloseTo(l.qrTop(), within());
    assertThat(l.qrTop() + l.height() / 2).isCloseTo(85, within());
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

  /** Reads the QR module rectangles back into a grid and compares it with the link's code. */
  private static boolean[][] assertModulesEncode(
      String group, String url, double x0, double y0, double size) {
    QrCode expected = OpsSvgRenderer.qrCode(url);
    assertThat(expected.version).isEqualTo(OpsSvgRenderer.QR_VERSION);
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
    return grid;
  }

  /** Draws the modules 8 pixels each with a 4-module quiet zone, and decodes the image. */
  private static String decodeWithZxing(boolean[][] grid) throws Exception {
    int n = grid.length;
    int px = 8;
    int side = (n + 8) * px;
    int[] pixels = new int[side * side];
    java.util.Arrays.fill(pixels, 0xFFFFFFFF);
    for (int y = 0; y < n; y++) {
      for (int x = 0; x < n; x++) {
        if (!grid[y][x]) continue;
        for (int dy = 0; dy < px; dy++) {
          for (int dx = 0; dx < px; dx++) {
            pixels[((y + 4) * px + dy) * side + (x + 4) * px + dx] = 0xFF000000;
          }
        }
      }
    }
    BinaryBitmap bitmap =
        new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(side, side, pixels)));
    return new QRCodeReader().decode(bitmap).getText();
  }
}
