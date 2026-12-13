package com.craftedbyk.api.puzzle.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

/** Tests for the round ("coaster") panel option added alongside the square tray. */
class CirclePanelTest {

  private CircleFractalJigsaw generate(double seed, int ncols, int nrows, int minP, int maxP) {
    CircleFractalJigsaw jig =
        new CircleFractalJigsaw(ncols, nrows, minP, maxP, new SinRandom(seed));
    jig.generateAll();
    return jig;
  }

  @Test
  void squarePanelArgIsIdenticalToLegacyOutput() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    // Passing SQUARE (with any diameter) must reproduce the legacy export
    // byte-for-byte.
    assertEquals(
        jig.exportSvg(6, 6, TileShape.CIRCULAR, 4),
        jig.exportSvg(6, 6, TileShape.CIRCULAR, 4, PanelShape.SQUARE, 110));
    assertEquals(
        jig.exportSvgNoOverlap(6, 6, TileShape.CIRCULAR, 4),
        jig.exportSvgNoOverlap(6, 6, TileShape.CIRCULAR, 4, PanelShape.SQUARE, 110));
    assertEquals(
        jig.exportSvgNoOverlapSinglePath(6, 6, TileShape.CIRCULAR, 4),
        jig.exportSvgNoOverlapSinglePath(6, 6, TileShape.CIRCULAR, 4, PanelShape.SQUARE, 110));
    assertEquals(
        jig.exportSvgColored(6, 6, TileShape.CIRCULAR, 4, 4242),
        jig.exportSvgColored(6, 6, TileShape.CIRCULAR, 4, 4242, PanelShape.SQUARE, 110));
    assertEquals(jig.createFrame(6, 6, 4), jig.createFrame(6, 6, 4, PanelShape.SQUARE, 110));
  }

  @Test
  void circlePanelDiffersFromSquarePanel() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    String square = jig.exportSvg(6, 6, TileShape.CIRCULAR, 4, PanelShape.SQUARE, 110);
    String circle = jig.exportSvg(6, 6, TileShape.CIRCULAR, 4, PanelShape.CIRCLE, 110);
    assertNotEquals(square, circle);
  }

  @Test
  void circlePanelCanvasMatchesDiameterAndTrimsPieces() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    String svg = jig.exportSvg(6, 6, TileShape.CIRCULAR, 4, PanelShape.CIRCLE, 110);
    assertTrue(svg.contains("width=\"110mm\""), "coaster canvas should be the requested diameter");
    assertTrue(svg.contains("height=\"110mm\""), "coaster canvas should be the requested diameter");
    assertFalse(svg.contains("clipPath"), "geometry is trimmed, not masked with a clip path");
    assertFalse(svg.contains("clip-path"), "geometry is trimmed, not masked with a clip path");
  }

  /**
   * Every coordinate of every path in the export must lie within the disc: trimmed piece geometry
   * never extends past the inner puzzle circle, and nothing at all extends past the outer coaster
   * edge. (Kept sub-arcs cannot bulge outside between endpoints — a crossing would have split them
   * — so endpoint checks suffice.)
   */
  @Test
  void trimmedExportsContainNoGeometryOutsideTheDisc() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    double cx = 54, cy = 54, outerR = 55, innerR = 49; // frame=6, diameter=110
    TileShape[] shapes = {TileShape.CIRCULAR, TileShape.SQUARE, TileShape.OCTAGONAL};
    for (TileShape shape : shapes) {
      String[] svgs = {
        jig.exportSvg(6, 6, shape, 4, PanelShape.CIRCLE, 110),
        jig.exportSvgNoOverlap(6, 6, shape, 4, PanelShape.CIRCLE, 110),
        jig.exportSvgNoOverlapSinglePath(6, 6, shape, 4, PanelShape.CIRCLE, 110),
        jig.exportSvgColored(6, 6, shape, 4, 4242, PanelShape.CIRCLE, 110)
      };
      for (String svg : svgs) {
        String outerFrameD = "M-1,54 A 55 55 0 0,1 109 54 A 55 55 0 0,1 -1 54 Z";
        for (String d : extractPathData(svg)) {
          double limit = d.equals(outerFrameD) ? outerR : innerR;
          for (double[] pt : pathCoords(d)) {
            double dist = Math.hypot(pt[0] - cx, pt[1] - cy);
            assertTrue(
                dist <= limit + 1e-6,
                shape
                    + ": point ("
                    + pt[0]
                    + ","
                    + pt[1]
                    + ") lies outside radius "
                    + limit
                    + " (dist="
                    + dist
                    + ")");
          }
        }
      }
    }
  }

  private static java.util.List<String> extractPathData(String svg) {
    java.util.List<String> out = new java.util.ArrayList<>();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("d=\"([^\"]*)\"").matcher(svg);
    while (m.find()) {
      out.add(m.group(1));
    }
    return out;
  }

  /**
   * Extracts the on-path coordinates (M/L targets and arc endpoints) from a path "d" string as
   * emitted by the generator (M, L, A, Z commands only).
   */
  private static java.util.List<double[]> pathCoords(String d) {
    java.util.List<double[]> pts = new java.util.ArrayList<>();
    String[] tok = d.trim().split("\\s+");
    for (int i = 0; i < tok.length; i++) {
      String t = tok[i];
      if (t.startsWith("M")) {
        String[] xy = t.substring(1).split(",");
        pts.add(new double[] {Double.parseDouble(xy[0]), Double.parseDouble(xy[1])});
      } else if (t.equals("A")) {
        // A rx ry xrot largeArc,sweep x y
        pts.add(new double[] {Double.parseDouble(tok[i + 5]), Double.parseDouble(tok[i + 6])});
        i += 6;
      } else if (t.equals("L")) {
        pts.add(new double[] {Double.parseDouble(tok[i + 1]), Double.parseDouble(tok[i + 2])});
        i += 2;
      }
      // "Z" carries no coordinates
    }
    return pts;
  }

  @Test
  void circleFrameIsArcBasedNotRoundedRectangle() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    String frame = jig.createFrame(6, 6, 4, PanelShape.CIRCLE, 110);
    // Disc is the grid centre (6 + 8*6 = 54, 54) with radius 55.
    assertTrue(frame.startsWith("M-1,54 "), "frame should start at the disc's left edge: " + frame);
    assertTrue(
        frame.contains("A 55 55 0 0,1"), "frame should be drawn from circular arcs: " + frame);
  }

  @Test
  void circlePanelHasInnerRingAndOuterFrameEdge() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    // frame=6, diameter=110 => outerR=55, innerR=49, disc centre (54,54).
    String svg = jig.exportSvgNoOverlap(6, 6, TileShape.CIRCULAR, 4, PanelShape.CIRCLE, 110);
    // The inner frame edge (radius 49) is cut where a piece touches it; the outer coaster edge
    // is one closed cut path.
    assertTrue(svg.contains("A 49 49 0 0,"), "inner frame edge missing: " + svg);
    assertTrue(svg.contains("d=\"M-1,54 A 55 55 0 0,1"), "outer coaster edge missing");
  }

  @Test
  void frameRingRadiusTracksFrameSize() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    // frame=10 => disc centre (10+48, 10+48) = (58,58), outerR=55, innerR=45.
    String svg = jig.exportSvgNoOverlap(10, 6, TileShape.CIRCULAR, 4, PanelShape.CIRCLE, 110);
    assertTrue(svg.contains("A 45 45 0 0,"), "inner frame edge should follow the frame size");
    assertFalse(svg.contains("A 49 49"), "no edge of the 6 mm ring");
    assertTrue(svg.contains("A 55 55 0 0,1"), "outer coaster edge missing");
  }

  /** The 120 mm coaster preset: 8 mm tiles (radius 4), 5 mm ring, 14 x 14 grid, 4-12 tiles. */
  private CircleFractalJigsaw coaster(double seed) {
    return generate(seed, 14, 14, 4, 12);
  }

  @Test
  void edgePartsSmallerThanOneTileJoinTheFrame() {
    double limit = CircleFractalJigsaw.sliverAreaMm2(4);
    assertEquals(64.0, limit, 1e-9);
    int slivers = 0;
    for (int seed = 1; seed <= 40; seed++) {
      CircleFractalJigsaw jig = coaster(seed);
      int all = 0;
      for (double area : jig.edgeLoopAreas(5, 4, TileShape.CIRCULAR, 120)) {
        if (area < limit) {
          slivers++;
        } else {
          all++;
        }
      }
      // Every kept part that touches the disc edge is at least one tile.
      for (List<CircleFractalJigsaw.Loop> piece : jig.keptLoops(5, 4, TileShape.CIRCULAR, 120)) {
        for (CircleFractalJigsaw.Loop loop : piece) {
          assertTrue(!loop.onDiscEdge || loop.area() >= limit, "seed " + seed);
        }
      }
      int count = jig.pieceCount(5, 4, TileShape.CIRCULAR, PanelShape.CIRCLE, 120);
      String colored = jig.exportSvgColored(5, 4, TileShape.CIRCULAR, 0, 1, PanelShape.CIRCLE, 120);
      assertEquals(coloredLoops(colored), count, "seed " + seed);
      assertTrue(count >= all, "seed " + seed);
    }
    assertTrue(slivers > 0, "the 120 mm coaster has slivers to join to the frame");
  }

  /**
   * Seed 4242: a tile arc of one piece comes 0.08 mm from the disc edge, so a 9 mm2 part hangs on a
   * thin neck. The neck is cut, the part joins the frame, and no kept piece has a neck.
   */
  @Test
  void thinNecksAtTheDiscEdgeAreCut() {
    for (int seed : new int[] {4242, 1, 2, 3, 4, 5}) {
      CircleFractalJigsaw jig = coaster(seed);
      for (List<CircleFractalJigsaw.Loop> piece : jig.keptLoops(5, 4, TileShape.CIRCULAR, 120)) {
        for (CircleFractalJigsaw.Loop loop : piece) {
          // disc centre (5 + 14 * 4) = 61, radius 55
          assertEquals(null, CircleFractalJigsaw.splitAtNeck(loop, 61, 61, 55), "seed " + seed);
        }
      }
    }
    String svg =
        coaster(4242).exportSvgNoOverlap(5, 4, TileShape.CIRCULAR, 0, PanelShape.CIRCLE, 120);
    assertTrue(svg.contains(" L "), "the neck is cut with a straight line");
    assertEquals(21, coaster(4242).pieceCount(5, 4, TileShape.CIRCULAR, PanelShape.CIRCLE, 120));
  }

  @Test
  void withoutARingNoPartJoinsTheFrame() {
    CircleFractalJigsaw jig = coaster(7);
    int all = 0;
    for (List<CircleFractalJigsaw.Loop> piece : jig.loopsAbove(0, 4, TileShape.CIRCULAR, 120, 0)) {
      all += piece.size();
    }
    // Without a ring there is no frame to join: every part is a piece, also the small ones.
    assertEquals(all, jig.pieceCount(0, 4, TileShape.CIRCULAR, PanelShape.CIRCLE, 120));
  }

  /**
   * The laser file has no open cut: each end point of a cut line meets at least one more cut line
   * (two where a line continues, three where two pieces and the frame ring meet), so every piece
   * and the frame ring are closed shapes. No edge is cut two times.
   */
  @Test
  void coasterCutLinesAreClosedAndCutOnce() {
    Pattern seg =
        Pattern.compile(
            "([MLA])\\s*(?:([-\\d.]+) [-\\d.]+ 0 [01],([01]) )?([-\\d.]+)[ ,]([-\\d.]+)");
    for (int seed = 1; seed <= 20; seed++) {
      String svg =
          coaster(seed).exportSvgNoOverlap(5, 4, TileShape.CIRCULAR, 0, PanelShape.CIRCLE, 120);
      Map<String, Integer> degree = new HashMap<>();
      Set<String> edges = new HashSet<>();
      Matcher paths = Pattern.compile(" d=\"([^\"]+)\"").matcher(svg);
      while (paths.find()) {
        String last = null;
        String first = null;
        Matcher m = seg.matcher(paths.group(1));
        while (m.find()) {
          String p = key(m.group(4), m.group(5));
          if (m.group(1).equals("M")) {
            last = p;
            first = p;
            continue;
          }
          // An arc and the same arc drawn the other way have opposite sweep flags.
          String sweep = m.group(3) == null ? "L" : m.group(2) + "/" + m.group(3);
          String back =
              m.group(3) == null ? "L" : m.group(2) + "/" + (1 - Integer.parseInt(m.group(3)));
          String edge =
              last.compareTo(p) < 0 ? last + "|" + p + "|" + sweep : p + "|" + last + "|" + back;
          if (!last.equals(p)) {
            assertTrue(edges.add(edge), "edge cut two times, seed " + seed + ": " + edge);
          }
          degree.merge(last, 1, Integer::sum);
          degree.merge(p, 1, Integer::sum);
          last = p;
        }
        assertTrue(first != null);
      }
      for (Map.Entry<String, Integer> e : degree.entrySet()) {
        assertTrue(e.getValue() >= 2, "open cut end at " + e.getKey() + ", seed " + seed);
      }
    }
  }

  private static String key(String x, String y) {
    return Math.round(Double.parseDouble(x) * 1000)
        + ","
        + Math.round(Double.parseDouble(y) * 1000);
  }

  @Test
  void allFourCircleExportsAreWellFormedXml() throws Exception {
    CircleFractalJigsaw jig = generate(7, 10, 10, 4, 25);
    double coloringSeed = 7 + 1000;
    String[] svgs = {
      jig.exportSvg(6, 6, TileShape.OCTAGONAL, 4, PanelShape.CIRCLE, 120),
      jig.exportSvgNoOverlap(6, 6, TileShape.SQUARE, 4, PanelShape.CIRCLE, 120),
      jig.exportSvgNoOverlapSinglePath(6, 6, TileShape.CIRCULAR, 4, PanelShape.CIRCLE, 120),
      jig.exportSvgColored(6, 6, TileShape.CIRCULAR, 4, coloringSeed, PanelShape.CIRCLE, 120),
    };
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    for (String svg : svgs) {
      Document doc =
          factory
              .newDocumentBuilder()
              .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
      assertEquals("svg", doc.getDocumentElement().getLocalName());
    }
  }

  @Test
  void squarePieceCountIsTheGeneratorCount() {
    CircleFractalJigsaw jig = generate(42, 8, 8, 4, 12);
    assertEquals(jig.npieces(), jig.pieceCount(6, 6, TileShape.CIRCULAR, PanelShape.SQUARE, 110));
  }

  /** Closed piece loops in the colored coaster export (the frame ring is Bark Brown). */
  private static int coloredLoops(String svg) {
    int loops = 0;
    for (String part : svg.split("<path ")) {
      if (!part.startsWith("fill=\"#")
          || part.startsWith("fill=\"" + CircleFractalJigsaw.BARK_BROWN)) {
        continue;
      }
      int d = part.indexOf(" d=\"");
      String path = part.substring(d + 4, part.indexOf('"', d + 4));
      loops += path.length() - path.replace("Z", "").length();
    }
    return loops;
  }

  @Test
  void circlePieceCountIsThePiecesThatTheLaserCuts() {
    boolean differs = false;
    for (int seed = 1; seed <= 20; seed++) {
      CircleFractalJigsaw jig = generate(seed, 9, 9, 2, 6);
      int count = jig.pieceCount(6, 6, TileShape.CIRCULAR, PanelShape.CIRCLE, 110);
      String colored = jig.exportSvgColored(6, 6, TileShape.CIRCULAR, 0, 1, PanelShape.CIRCLE, 110);
      assertEquals(coloredLoops(colored), count, "seed " + seed);
      differs |= count != jig.npieces();
    }
    // On a 110 mm disc the edge cuts and drops pieces, so the grid count is not the real count.
    assertTrue(differs);
  }
}
