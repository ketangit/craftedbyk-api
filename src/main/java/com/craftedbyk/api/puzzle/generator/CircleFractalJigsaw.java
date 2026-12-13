package com.craftedbyk.api.puzzle.generator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Procedural "fractal" jigsaw generator. Faithful port of the reference CircleFractalJigsaw: tiles
 * on a square grid are joined diagonally to form pieces, then rendered as chains of quarter-circle
 * arcs (or octagonal / square approximations).
 *
 * <p>The puzzle pieces are independent of the overall {@link PanelShape}: a square
 * (rounded-rectangle) tray and a circular coaster share identical piece geometry. The panel only
 * changes the outer frame outline, the SVG canvas, and — for the circular coaster — the pieces are
 * geometrically trimmed to the disc, so exports contain no cut lines outside the puzzle circle.
 */
public final class CircleFractalJigsaw {

  private final int ncols;
  private final int nrows;
  private final int minPieceLen;
  private final int maxPieceLen;
  private final CellGrid grid;
  private final RandomSource rng;
  private final List<List<DiagonalConnection>> pieces = new ArrayList<List<DiagonalConnection>>();

  public CircleFractalJigsaw(
      int ncols, int nrows, int minPieceLen, int maxPieceLen, RandomSource rng) {
    this.ncols = ncols;
    this.nrows = nrows;
    this.minPieceLen = minPieceLen;
    this.maxPieceLen = maxPieceLen;
    this.grid = new CellGrid(ncols, nrows);
    this.rng = rng;
  }

  /** Runs the full reference pipeline: generate, then fill holes. */
  public void generateAll() {
    while (grid.nUnvisited() > 0) {
      createPiece();
    }
    regenerateGrid();
    while (fillHoles(false)) {
      // repeat until no more holes can be filled strictly
    }
    fillHoles(true);
  }

  private List<DiagonalConnection> possibleConnections(
      List<TileNode> myTiles, boolean allowPartials) {
    List<DiagonalConnection> pcs = new ArrayList<DiagonalConnection>();
    int[][] neighbors = {{-1, -1}, {-1, 1}, {1, -1}, {1, 1}};
    for (TileNode v : myTiles) {
      if (v.hasConnections || allowPartials) {
        v.hasConnections = false;
        for (int[] n : neighbors) {
          int cx = v.x + n[0];
          int cy = v.y + n[1];
          if (grid.isTileValid(cx, cy) && findTile(myTiles, cx, cy) == null) {
            TileNode cpt = new TileNode(cx, cy);
            boolean visited = grid.isTileVisited(cpt);
            DiagonalConnection dc = new DiagonalConnection(v, cpt, !visited);
            if (grid.isCellEmpty(dc.cellX(), dc.cellY())) {
              if (allowPartials || !visited) {
                pcs.add(dc);
                v.hasConnections = true;
              }
            }
          }
        }
      }
    }
    return pcs;
  }

  private static TileNode findTile(List<TileNode> tiles, int x, int y) {
    for (TileNode t : tiles) {
      if (t.x == x && t.y == y) return t;
    }
    return null;
  }

  private void createPiece() {
    List<TileNode> myTiles = new ArrayList<TileNode>();
    List<DiagonalConnection> myConnections = new ArrayList<DiagonalConnection>();
    int targetPieceLen = (int) Math.round(rng.uniform(minPieceLen, maxPieceLen));

    TileNode vi = grid.randomEmptyTile(rng);
    myTiles.add(vi);
    grid.visitTile(vi);

    while (grid.nUnvisited() > 0 && myTiles.size() < targetPieceLen) {
      List<DiagonalConnection> pcs = possibleConnections(myTiles, false);
      if (pcs.isEmpty()) {
        break;
      }
      DiagonalConnection chosen = pcs.get((int) Math.floor(rng.uniform(0, pcs.size())));
      myConnections.add(chosen);
      myTiles.add(chosen.p2());
      grid.occupyCell(chosen.cellX(), chosen.cellY());
      grid.visitTile(chosen.p2());
    }

    if (myTiles.size() >= minPieceLen) {
      pieces.add(myConnections);
    } else {
      for (DiagonalConnection c : myConnections) {
        grid.liberateCell(c.cellX(), c.cellY());
      }
    }
  }

  private boolean fillHoles(boolean allowPartials) {
    boolean filled = false;
    pieces.sort(
        new java.util.Comparator<List<DiagonalConnection>>() {
          @Override
          public int compare(List<DiagonalConnection> a, List<DiagonalConnection> b) {
            return a.size() - b.size();
          }
        });
    for (List<DiagonalConnection> p : pieces) {
      List<TileNode> tiles = new ArrayList<TileNode>();
      tiles.add(p.get(0).p1());
      for (DiagonalConnection con : p) {
        tiles.add(con.p2());
      }
      // Reference used Array.forEach, which does not visit elements
      // appended during iteration: iterate over the initial range only.
      int initialCount = tiles.size();
      for (int i = 0; i < initialCount; i++) {
        TileNode v = tiles.get(i);
        List<DiagonalConnection> pcs =
            possibleConnections(java.util.Collections.singletonList(v), allowPartials);
        if (!pcs.isEmpty()) {
          for (DiagonalConnection pc : pcs) {
            if (findTile(tiles, pc.p2().x, pc.p2().y) != null) {
              continue;
            }
            p.add(pc);
            tiles.add(pc.p2());
            filled = true;
            grid.occupyCell(pc.cellX(), pc.cellY());
            grid.visitTile(pc.p2());
          }
        }
      }
    }
    return filled;
  }

  private void regenerateGrid() {
    grid.reset();
    for (List<DiagonalConnection> p : pieces) {
      for (DiagonalConnection c : p) {
        if (!grid.isTileVisited(c.p1())) {
          grid.visitTile(c.p1());
        }
        if (c.p2Taken() && !grid.isTileVisited(c.p2())) {
          grid.visitTile(c.p2());
        }
        grid.occupyCell(c.cellX(), c.cellY());
      }
    }
  }

  static void addArcs(
      DiagonalConnection con,
      List<DiagonalConnection> connections,
      List<Arc> arcs,
      double rad,
      double frame,
      boolean first) {
    Arc newArc;
    switch (con.quad()) {
      case 0:
        newArc = new Arc(con.p1().x + 1, con.p1().y, rad, frame, 1, 1);
        break;
      case 1:
        newArc = new Arc(con.p1().x, con.p1().y - 1, rad, frame, 2, 1);
        break;
      case 2:
        newArc = new Arc(con.p1().x - 1, con.p1().y, rad, frame, 3, 1);
        break;
      default:
        newArc = new Arc(con.p1().x, con.p1().y + 1, rad, frame, 0, 1);
        break;
    }
    arcs.add(newArc);

    if (con.p2Taken()) {
      int[] p2quads = {(con.quad() + 3) % 4, (con.quad() + 4) % 4, (con.quad() + 5) % 4};
      for (int q : p2quads) {
        DiagonalConnection pct = DiagonalConnection.fromPointAndQuad(con.p2(), q, true);
        DiagonalConnection pcnt = DiagonalConnection.fromPointAndQuad(con.p2(), q, false);
        DiagonalConnection foundTaken = findConnection(connections, pct);
        if (foundTaken != null) {
          addArcs(foundTaken, connections, arcs, rad, frame, false);
        } else {
          DiagonalConnection foundNotTaken = findConnection(connections, pcnt);
          if (foundNotTaken != null) {
            addArcs(foundNotTaken, connections, arcs, rad, frame, false);
          } else {
            arcs.add(new Arc(con.p2().x, con.p2().y, rad, frame, q, 0));
          }
        }
      }
    } else {
      arcs.add(new Arc(con.p2().x, con.p2().y, rad, frame, (con.quad() + 2) % 4, 1));
    }

    switch (con.quad()) {
      case 0:
        newArc = new Arc(con.p1().x, con.p1().y - 1, rad, frame, 3, 1);
        break;
      case 1:
        newArc = new Arc(con.p1().x - 1, con.p1().y, rad, frame, 0, 1);
        break;
      case 2:
        newArc = new Arc(con.p1().x, con.p1().y + 1, rad, frame, 1, 1);
        break;
      default:
        newArc = new Arc(con.p1().x + 1, con.p1().y, rad, frame, 2, 1);
        break;
    }
    arcs.add(newArc);

    if (first) {
      int[] p1quads = {(con.quad() + 1) % 4, (con.quad() + 2) % 4, (con.quad() + 3) % 4};
      for (int q : p1quads) {
        DiagonalConnection pct = DiagonalConnection.fromPointAndQuad(con.p1(), q, true);
        DiagonalConnection pcnt = DiagonalConnection.fromPointAndQuad(con.p1(), q, false);
        DiagonalConnection foundTaken = findConnection(connections, pct);
        if (foundTaken != null) {
          addArcs(foundTaken, connections, arcs, rad, frame, false);
        } else {
          DiagonalConnection foundNotTaken = findConnection(connections, pcnt);
          if (foundNotTaken != null) {
            addArcs(foundNotTaken, connections, arcs, rad, frame, false);
          } else {
            arcs.add(new Arc(con.p1().x, con.p1().y, rad, frame, q, 0));
          }
        }
      }
    }
  }

  private static DiagonalConnection findConnection(
      List<DiagonalConnection> connections, DiagonalConnection target) {
    for (DiagonalConnection c : connections) {
      if (c.eq(target)) return c;
    }
    return null;
  }

  public int npieces() {
    return pieces.size();
  }

  /** Distinct tile count per piece (for stats, pricing and tests). */
  public List<Integer> pieceTileCounts() {
    List<Integer> counts = new ArrayList<Integer>();
    for (List<DiagonalConnection> p : pieces) {
      Set<String> tiles = new LinkedHashSet<String>();
      for (DiagonalConnection c : p) {
        tiles.add(c.p1().x + "," + c.p1().y);
        tiles.add(c.p2().x + "," + c.p2().y);
      }
      counts.add(tiles.size());
    }
    return counts;
  }

  /** Closed outline path ("d" attribute) for every piece. */
  public List<String> multipaths(double frame, double rad, TileShape shape) {
    List<String> paths = new ArrayList<String>();
    for (List<DiagonalConnection> p : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(p.get(0), p, arcs, rad, frame, true);
      StringBuilder d = new StringBuilder();
      d.append("M")
          .append(Svg.fmt(arcs.get(0).spx()))
          .append(",")
          .append(Svg.fmt(arcs.get(0).spy()))
          .append(" ");
      for (Arc a : arcs) {
        d.append(a.svg(shape));
      }
      d.append("Z");
      paths.add(d.toString());
    }
    return paths;
  }

  private String svgHeader(double frame, double rad) {
    double width = ncols * 2 * rad + 2 * frame;
    double height = nrows * 2 * rad + 2 * frame;
    return "<?xml version=\"1.0\" encoding=\"utf-8\" ?><svg baseProfile=\"full\" height=\""
        + Svg.fmt(height)
        + "mm\" version=\"1.1\" viewBox=\"0 0 "
        + Svg.fmt(width)
        + " "
        + Svg.fmt(height)
        + "\" width=\""
        + Svg.fmt(width)
        + "mm\" xmlns=\"http://www.w3.org/2000/svg\""
        + " xmlns:ev=\"http://www.w3.org/2001/xml-events\""
        + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"><defs />";
  }

  private static String framePathElement(String frameD) {
    return "<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"" + frameD + "\"></path>";
  }

  /** Rounded-rectangle frame path. Port of reference createframe(). */
  public String createFrame(double frame, double rad, double frameCorner) {
    double width = ncols * 2 * rad + 2 * frame;
    double height = nrows * 2 * rad + 2 * frame;
    StringBuilder d = new StringBuilder();
    d.append("M").append(Svg.fmt(frameCorner)).append(",0 ");
    d.append("H ").append(Svg.fmt(width - frameCorner));
    if (frameCorner > 0) {
      d.append("A ")
          .append(Svg.fmt(frameCorner))
          .append(" ")
          .append(Svg.fmt(frameCorner))
          .append(" 0 0,1 ")
          .append(Svg.fmt(width))
          .append(" ")
          .append(Svg.fmt(frameCorner))
          .append(" ");
    }
    d.append("V ").append(Svg.fmt(height - frameCorner));
    if (frameCorner > 0) {
      d.append("A ")
          .append(Svg.fmt(frameCorner))
          .append(" ")
          .append(Svg.fmt(frameCorner))
          .append(" 0 0,1 ")
          .append(Svg.fmt(width - frameCorner))
          .append(" ")
          .append(Svg.fmt(height))
          .append(" ");
    }
    d.append("H ").append(Svg.fmt(frameCorner));
    if (frameCorner > 0) {
      d.append("A ")
          .append(Svg.fmt(frameCorner))
          .append(" ")
          .append(Svg.fmt(frameCorner))
          .append(" 0 0,1 0 ")
          .append(Svg.fmt(height - frameCorner))
          .append(" ");
    }
    d.append("V ").append(Svg.fmt(frameCorner));
    if (frameCorner > 0) {
      d.append("A ")
          .append(Svg.fmt(frameCorner))
          .append(" ")
          .append(Svg.fmt(frameCorner))
          .append(" 0 0,1 ")
          .append(Svg.fmt(frameCorner))
          .append(" 0 ");
    }
    d.append("Z");
    return d.toString();
  }

  /**
   * Overlapping export: every piece is an individually contoured closed path (shared edges drawn
   * twice). Good for CNC milling and for cutting replacement pieces.
   */
  public String exportSvg(double frame, double rad, TileShape shape, double frameCorner) {
    StringBuilder data = new StringBuilder(svgHeader(frame, rad));
    for (List<DiagonalConnection> p : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(p.get(0), p, arcs, rad, frame, true);
      data.append("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"M")
          .append(Svg.fmt(arcs.get(0).spx()))
          .append(",")
          .append(Svg.fmt(arcs.get(0).spy()))
          .append(" ");
      for (Arc a : arcs) {
        data.append(a.svg(shape));
      }
      data.append("Z\"></path>");
    }
    data.append(framePathElement(createFrame(frame, rad, frameCorner)));
    data.append("</svg>");
    return data.toString();
  }

  /**
   * Non-overlapping export: each shared edge appears exactly once, so the file can be laser-cut
   * directly without double-cutting.
   */
  public String exportSvgNoOverlap(double frame, double rad, TileShape shape, double frameCorner) {
    StringBuilder data = new StringBuilder(svgHeader(frame, rad));
    Set<String> allArcs = new LinkedHashSet<String>();
    for (List<DiagonalConnection> p : pieces) {
      boolean inPath = false;
      StringBuilder path = new StringBuilder();
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(p.get(0), p, arcs, rad, frame, true);
      for (Arc a : arcs) {
        if (allArcs.contains(a.key())) {
          if (inPath) {
            path.append("\"></path>");
            data.append(path);
            inPath = false;
          }
        } else {
          allArcs.add(a.key());
          if (!inPath) {
            path =
                new StringBuilder("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"M")
                    .append(Svg.fmt(a.spx()))
                    .append(",")
                    .append(Svg.fmt(a.spy()))
                    .append(" ");
            inPath = true;
          }
          path.append(a.svg(shape));
        }
      }
      if (inPath) {
        path.append("\"></path>");
        data.append(path);
      }
    }
    data.append(framePathElement(createFrame(frame, rad, frameCorner)));
    data.append("</svg>");
    return data.toString();
  }

  /**
   * Non-overlapping export as one single SVG path element (works better with some laser
   * controllers, e.g. Trotec).
   */
  public String exportSvgNoOverlapSinglePath(
      double frame, double rad, TileShape shape, double frameCorner) {
    StringBuilder data = new StringBuilder(svgHeader(frame, rad));
    Set<String> allArcs = new LinkedHashSet<String>();
    data.append("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"");
    double curX = -1, curY = -1;
    for (List<DiagonalConnection> p : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(p.get(0), p, arcs, rad, frame, true);
      for (Arc a : arcs) {
        if (!allArcs.contains(a.key())) {
          allArcs.add(a.key());
          if (!a.spEquals(curX, curY)) {
            data.append("M")
                .append(Svg.fmt(a.spx()))
                .append(",")
                .append(Svg.fmt(a.spy()))
                .append(" ");
          }
          data.append(a.svg(shape));
          curX = a.epx();
          curY = a.epy();
        }
      }
    }
    data.append("\"></path>");
    data.append(framePathElement(createFrame(frame, rad, frameCorner)));
    data.append("</svg>");
    return data.toString();
  }

  /**
   * FolkArt Bark Brown (2907CA) — always the outer edge / frame on coloured sheets. The only copy
   * of this value: the preview PNG and the operator API use this constant.
   */
  public static final String BARK_BROWN = "#4A3526";

  /**
   * Vivid acrylic interior colours, high adjacent contrast. The only copy of the palette: the
   * website gets the piece colours from the API. The paints are listed in docs/COLORS.md
   */
  // Part of ref catalog revision 1 (RefCatalog): engraved QR codes give these colors in this
  // order. A change needs a new revision that keeps this list for revision 1.
  private static final String[] ACRYLIC_PIECE_COLORS = {
    "#F7831A", "#2EB24A", "#2350B5", "#FFD21A", "#7B2D8E", "#1BB6C1", "#D61F3A", "#A6CE39",
    "#D43F7C", "#1487A6", "#A6477F", "#4FD1C5", "#8A2F4A", "#20308F", "#E22128"
  };

  /** Quantised vertex key so shared boundary points between pieces compare equal. */
  private static String vertexKey(double x, double y) {
    return Math.round(x * 1000) + ":" + Math.round(y * 1000);
  }

  /**
   * Assigns a bright colour to every piece so that adjacent pieces (those that share a boundary
   * vertex) never share a colour — a greedy map-colouring over the piece adjacency graph, biased
   * toward the least-used colour. The coloured export, the preview PNG and the {@code /ops} preview
   * ({@link #pieceColors}) all use this one assignment.
   */
  private List<String> assignPieceColors(double frame, double rad) {
    int n = pieces.size();
    List<Set<String>> verts = new ArrayList<Set<String>>();
    for (List<DiagonalConnection> p : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(p.get(0), p, arcs, rad, frame, true);
      Set<String> vs = new LinkedHashSet<String>();
      for (Arc a : arcs) {
        vs.add(vertexKey(a.spx(), a.spy()));
        vs.add(vertexKey(a.epx(), a.epy()));
      }
      verts.add(vs);
    }
    Map<String, List<Integer>> byVertex = new LinkedHashMap<String, List<Integer>>();
    for (int i = 0; i < n; i++) {
      for (String v : verts.get(i)) {
        byVertex.computeIfAbsent(v, k -> new ArrayList<Integer>()).add(i);
      }
    }
    List<Set<Integer>> adj = new ArrayList<Set<Integer>>();
    for (int i = 0; i < n; i++) {
      adj.add(new LinkedHashSet<Integer>());
    }
    for (List<Integer> arr : byVertex.values()) {
      if (arr.size() < 2) continue;
      for (int a = 0; a < arr.size(); a++) {
        for (int b = a + 1; b < arr.size(); b++) {
          adj.get(arr.get(a)).add(arr.get(b));
          adj.get(arr.get(b)).add(arr.get(a));
        }
      }
    }
    int c = ACRYLIC_PIECE_COLORS.length;
    int[] colorIdx = new int[n];
    java.util.Arrays.fill(colorIdx, -1);
    int[] usage = new int[c];
    for (int i = 0; i < n; i++) {
      Set<Integer> banned = new HashSet<Integer>();
      for (int nb : adj.get(i)) {
        if (colorIdx[nb] >= 0) banned.add(colorIdx[nb]);
      }
      int best = -1;
      for (int k = 0; k < c; k++) {
        if (banned.contains(k)) continue;
        if (best == -1 || usage[k] < usage[best]) best = k;
      }
      if (best == -1) {
        best = 0;
        for (int k = 1; k < c; k++) {
          if (usage[k] < usage[best]) best = k;
        }
      }
      colorIdx[i] = best;
      usage[best]++;
    }
    List<String> out = new ArrayList<String>();
    for (int i = 0; i < n; i++) {
      out.add(ACRYLIC_PIECE_COLORS[colorIdx[i]]);
    }
    return out;
  }

  /**
   * The colour of each piece, in the order of {@link #multipaths} (all pieces, also those that a
   * circular panel trims away). The same colours as {@link #exportSvgColored}.
   */
  public List<String> pieceColors(double frame, double rad) {
    return assignPieceColors(frame, rad);
  }

  /** Frame path drawn as a Bark Brown edge (for the coloured solution sheet). */
  private static String coloredFrameElement(String frameD) {
    return "<path fill=\"none\" stroke=\""
        + BARK_BROWN
        + "\" stroke-width=\"0.6\" d=\""
        + frameD
        + "\"></path>";
  }

  /**
   * Colored export: filled piece shapes for the box cover / solution sheet. Each piece gets a
   * bright acrylic colour, assigned so neighbouring pieces never match; the outer edge is Bark
   * Brown.
   */
  public String exportSvgColored(
      double frame, double rad, TileShape shape, double frameCorner, double coloringSeed) {
    StringBuilder data = new StringBuilder(svgHeader(frame, rad));
    List<String> colors = assignPieceColors(frame, rad);
    List<String> paths = multipaths(frame, rad, shape);
    for (int i = 0; i < paths.size(); i++) {
      data.append("<path fill=\"")
          .append(colors.get(i))
          .append("\" stroke=\"")
          .append(BARK_BROWN)
          .append("\" stroke-width=\"")
          .append(Svg.fmt(rad / 20.0))
          .append("\" d=\"")
          .append(paths.get(i))
          .append("\"></path>");
    }
    data.append(coloredFrameElement(createFrame(frame, rad, frameCorner)));
    data.append("</svg>");
    return data.toString();
  }

  // ---------------------------------------------------------------------------
  // Circular ("coaster") panel support.
  //
  // Pieces are geometrically trimmed to the disc — see DiscClipper.
  //
  // The piece geometry above is panel-agnostic. The overloads below add a second
  // panel shape: a round disc. When the requested panel is SQUARE they delegate
  // to the original methods verbatim, so the square output (and the golden-file
  // tests that pin it) is unaffected. When the panel is CIRCLE they emit a round
  // frame, a square SVG canvas sized to the diameter and centred on the disc,
  // and geometrically trim the pieces to the inner disc (see DiscClipper): arcs
  // are split exactly at the circle boundary and anything outside is dropped,
  // so laser controllers (which ignore SVG clip paths) never cut outside the
  // puzzle circle or into the frame ring.
  // ---------------------------------------------------------------------------

  /** Grid centre X in millimetres (pieces are inset from the canvas by {@code frame}). */
  private double gridCenterX(double frame, double rad) {
    return frame + ncols * rad;
  }

  /** Grid centre Y in millimetres. */
  private double gridCenterY(double frame, double rad) {
    return frame + nrows * rad;
  }

  /** Closed circle outline as an SVG path "d" string, centred on (cx, cy). */
  private static String circleFramePath(double cx, double cy, double r) {
    StringBuilder d = new StringBuilder();
    d.append("M").append(Svg.fmt(cx - r)).append(",").append(Svg.fmt(cy)).append(" ");
    d.append("A ")
        .append(Svg.fmt(r))
        .append(" ")
        .append(Svg.fmt(r))
        .append(" 0 0,1 ")
        .append(Svg.fmt(cx + r))
        .append(" ")
        .append(Svg.fmt(cy))
        .append(" ");
    d.append("A ")
        .append(Svg.fmt(r))
        .append(" ")
        .append(Svg.fmt(r))
        .append(" 0 0,1 ")
        .append(Svg.fmt(cx - r))
        .append(" ")
        .append(Svg.fmt(cy))
        .append(" ");
    d.append("Z");
    return d.toString();
  }

  /**
   * SVG header for a circular panel: square canvas of {@code diameter}, centred on the disc. No
   * clip path is emitted — pieces are geometrically trimmed to the disc instead.
   */
  private String svgHeaderCircle(double cx, double cy, double r, double diameter) {
    double minX = cx - r;
    double minY = cy - r;
    return "<?xml version=\"1.0\" encoding=\"utf-8\" ?><svg baseProfile=\"full\" height=\""
        + Svg.fmt(diameter)
        + "mm\" version=\"1.1\" viewBox=\""
        + Svg.fmt(minX)
        + " "
        + Svg.fmt(minY)
        + " "
        + Svg.fmt(diameter)
        + " "
        + Svg.fmt(diameter)
        + "\" width=\""
        + Svg.fmt(diameter)
        + "mm\" xmlns=\"http://www.w3.org/2000/svg\""
        + " xmlns:ev=\"http://www.w3.org/2001/xml-events\""
        + " xmlns:xlink=\"http://www.w3.org/1999/xlink\"><defs />";
  }

  /** Point-coincidence test used when stitching trimmed segments together. */
  private static boolean near(double x1, double y1, double x2, double y2) {
    return Math.abs(x1 - x2) <= DiscClipper.EPS && Math.abs(y1 - y2) <= DiscClipper.EPS;
  }

  /**
   * Frame outline path for either panel shape. SQUARE returns the original rounded-rectangle;
   * CIRCLE returns a disc of the given diameter centred on the puzzle grid.
   */
  public String createFrame(
      double frame, double rad, double frameCorner, PanelShape panel, double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return createFrame(frame, rad, frameCorner);
    }
    double r = diameter / 2.0;
    return circleFramePath(gridCenterX(frame, rad), gridCenterY(frame, rad), r);
  }

  // ---------------------------------------------------------------------------
  // Trimmed pieces and edge slivers.
  //
  // The disc edge cuts some pieces into small parts ("slivers"). A part that touches the disc edge
  // and is smaller than sliverAreaMm2(rad) joins the frame ring: it is not cut, not drawn as a
  // piece and not counted. The frame ring is then the ring plus these parts, so the laser cuts the
  // inner edge of the ring only where a kept piece touches it.
  // ---------------------------------------------------------------------------

  /**
   * A part of a trimmed piece that touches the disc edge and has less area than one tile ((2 x
   * rad)^2) joins the frame ring. Measured on the 120 mm coaster (8 mm tiles, 200 seeds): the
   * slivers are 8-24 mm2 and the next parts start at about 32 mm2; parts below one tile are too
   * small to cut and to hold.
   */
  public static final double SLIVER_TILE_FRACTION = 1.0;

  /**
   * Where the outline of a trimmed piece comes closer than this (mm) to its own edge on the disc,
   * the piece has a thin neck that the laser kerf cuts through. The neck is cut with a short
   * straight line, and each part is a loop of its own (then the sliver rule applies to each part).
   */
  public static final double NECK_MM = 1.0;

  /** The sliver limit in mm2 for tiles of radius {@code rad}. */
  public static double sliverAreaMm2(double rad) {
    return SLIVER_TILE_FRACTION * 4 * rad * rad;
  }

  /** One closed outline of a trimmed piece, as segments in drawing order. */
  static final class Loop {
    final List<DiscClipper.Seg> segs;
    final boolean onDiscEdge; // true if the loop has a bridge along the disc edge

    Loop(List<DiscClipper.Seg> segs) {
      this.segs = segs;
      boolean edge = false;
      for (DiscClipper.Seg s : segs) {
        edge |= s.bridge;
      }
      this.onDiscEdge = edge;
    }

    /** The area of the loop in mm2. */
    double area() {
      double sum = 0;
      for (DiscClipper.Seg s : segs) {
        sum += s.doubleArea();
      }
      return Math.abs(sum) / 2;
    }

    String svg() {
      DiscClipper.Seg first = segs.get(0);
      StringBuilder d = new StringBuilder();
      d.append("M").append(Svg.fmt(first.sx)).append(",").append(Svg.fmt(first.sy)).append(" ");
      for (DiscClipper.Seg s : segs) {
        d.append(s.svg());
      }
      return d.append("Z").toString();
    }
  }

  /**
   * The loops of each piece after the trim to the disc of radius {@code diameter / 2 - frame}, in
   * piece order. A piece outside the disc has no loops. When {@code frame > 0}, slivers (see {@link
   * #sliverAreaMm2}) are removed: they are part of the frame ring.
   */
  List<List<Loop>> keptLoops(double frame, double rad, TileShape shape, double diameter) {
    return loopsAbove(frame, rad, shape, diameter, frame > 0 ? sliverAreaMm2(rad) : 0);
  }

  /**
   * The loops of each piece; loops on the disc edge with less area than {@code limit} are left out.
   */
  List<List<Loop>> loopsAbove(
      double frame, double rad, TileShape shape, double diameter, double limit) {
    double innerR = Math.max(0, diameter / 2.0 - frame);
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    List<List<Loop>> out = new ArrayList<List<Loop>>();
    for (List<DiagonalConnection> piece : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(piece.get(0), piece, arcs, rad, frame, true);
      List<DiscClipper.Seg> segs = new ArrayList<DiscClipper.Seg>();
      for (Arc a : arcs) {
        segs.addAll(DiscClipper.clip(a, shape, cx, cy, innerR));
      }
      List<Loop> kept = new ArrayList<Loop>();
      if (!segs.isEmpty()) {
        int sweep = pieceWinding(arcs) > 0 ? 1 : 0;
        for (Loop loop : splitNecks(trimmedLoops(segs, cx, cy, innerR, sweep), cx, cy, innerR)) {
          if (!(loop.onDiscEdge && loop.area() < limit)) {
            kept.add(loop);
          }
        }
      }
      out.add(kept);
    }
    return out;
  }

  /** The areas (mm2) of all trimmed loops that touch the disc edge, slivers included. */
  List<Double> edgeLoopAreas(double frame, double rad, TileShape shape, double diameter) {
    double innerR = Math.max(0, diameter / 2.0 - frame);
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    List<Double> areas = new ArrayList<Double>();
    for (List<DiagonalConnection> piece : pieces) {
      List<Arc> arcs = new ArrayList<Arc>();
      addArcs(piece.get(0), piece, arcs, rad, frame, true);
      List<DiscClipper.Seg> segs = new ArrayList<DiscClipper.Seg>();
      for (Arc a : arcs) {
        segs.addAll(DiscClipper.clip(a, shape, cx, cy, innerR));
      }
      if (segs.isEmpty()) {
        continue;
      }
      int sweep = pieceWinding(arcs) > 0 ? 1 : 0;
      for (Loop loop : splitNecks(trimmedLoops(segs, cx, cy, innerR, sweep), cx, cy, innerR)) {
        if (loop.onDiscEdge) {
          areas.add(Double.valueOf(loop.area()));
        }
      }
    }
    return areas;
  }

  /** Path data of the kept loops of one piece: one closed subpath for each loop. */
  private static String loopsSvg(List<Loop> loops) {
    StringBuilder d = new StringBuilder();
    for (Loop loop : loops) {
      if (d.length() > 0) {
        d.append(" "); // separate subpaths: "Z M…", not "ZM…"
      }
      d.append(loop.svg());
    }
    return d.toString();
  }

  /**
   * The cut segments of a circular panel without the outer edge: every edge of a kept piece, once.
   * Two pieces share an edge, so the second copy (in either direction) is skipped.
   */
  private static List<DiscClipper.Seg> uniqueCutSegs(List<List<Loop>> loops) {
    Set<String> seen = new LinkedHashSet<String>();
    List<DiscClipper.Seg> out = new ArrayList<DiscClipper.Seg>();
    for (List<Loop> piece : loops) {
      for (Loop loop : piece) {
        for (DiscClipper.Seg s : loop.segs) {
          String a = pointKey(s.sx, s.sy);
          String b = pointKey(s.ex, s.ey);
          String key =
              (a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a)
                  + (s.isArc ? "|" + Svg.fmt(s.r) : "|L");
          if (seen.add(key)) {
            out.add(s);
          }
        }
      }
    }
    return out;
  }

  /** A point rounded to 0.0001 mm, for the shared-edge test. */
  private static String pointKey(double x, double y) {
    return Math.round(x * 10000) + "," + Math.round(y * 10000);
  }

  /** The outer edge of the coaster (the inner edge of the ring comes from the kept pieces). */
  private String outerEdgeElement(double cx, double cy, double outerR) {
    return framePathElement(circleFramePath(cx, cy, outerR));
  }

  /** Overlapping export, panel-aware: the closed outline of each kept piece. */
  public String exportSvg(
      double frame,
      double rad,
      TileShape shape,
      double frameCorner,
      PanelShape panel,
      double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return exportSvg(frame, rad, shape, frameCorner);
    }
    double outerR = diameter / 2.0;
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    StringBuilder data = new StringBuilder(svgHeaderCircle(cx, cy, outerR, diameter));
    for (List<Loop> piece : keptLoops(frame, rad, shape, diameter)) {
      if (piece.isEmpty()) {
        continue; // outside the disc, or only slivers
      }
      data.append("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"")
          .append(loopsSvg(piece))
          .append("\"></path>");
    }
    data.append(outerEdgeElement(cx, cy, outerR));
    data.append("</svg>");
    return data.toString();
  }

  /** Non-overlapping export, panel-aware: each cut line once, in connected runs. */
  public String exportSvgNoOverlap(
      double frame,
      double rad,
      TileShape shape,
      double frameCorner,
      PanelShape panel,
      double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return exportSvgNoOverlap(frame, rad, shape, frameCorner);
    }
    double outerR = diameter / 2.0;
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    StringBuilder data = new StringBuilder(svgHeaderCircle(cx, cy, outerR, diameter));
    StringBuilder path = null;
    double curX = 0, curY = 0;
    for (DiscClipper.Seg s : uniqueCutSegs(keptLoops(frame, rad, shape, diameter))) {
      if (frame <= 0 && s.bridge) {
        continue; // without a ring the disc edge is the outer edge, which is cut below
      }
      if (path == null || !near(curX, curY, s.sx, s.sy)) {
        if (path != null) {
          data.append(path).append("\"></path>");
        }
        path =
            new StringBuilder("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"M")
                .append(Svg.fmt(s.sx))
                .append(",")
                .append(Svg.fmt(s.sy))
                .append(" ");
      }
      path.append(s.svg());
      curX = s.ex;
      curY = s.ey;
    }
    if (path != null) {
      data.append(path).append("\"></path>");
    }
    data.append(outerEdgeElement(cx, cy, outerR));
    data.append("</svg>");
    return data.toString();
  }

  /** Single-path non-overlapping export, panel-aware. */
  public String exportSvgNoOverlapSinglePath(
      double frame,
      double rad,
      TileShape shape,
      double frameCorner,
      PanelShape panel,
      double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return exportSvgNoOverlapSinglePath(frame, rad, shape, frameCorner);
    }
    double outerR = diameter / 2.0;
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    StringBuilder data = new StringBuilder(svgHeaderCircle(cx, cy, outerR, diameter));
    data.append("<path fill=\"none\" stroke=\"black\" stroke-width=\"0.1\" d=\"");
    double curX = Double.NaN, curY = Double.NaN;
    for (DiscClipper.Seg s : uniqueCutSegs(keptLoops(frame, rad, shape, diameter))) {
      if (frame <= 0 && s.bridge) {
        continue;
      }
      if (Double.isNaN(curX) || !near(curX, curY, s.sx, s.sy)) {
        data.append("M").append(Svg.fmt(s.sx)).append(",").append(Svg.fmt(s.sy)).append(" ");
      }
      data.append(s.svg());
      curX = s.ex;
      curY = s.ey;
    }
    data.append("\"></path>");
    data.append(outerEdgeElement(cx, cy, outerR));
    data.append("</svg>");
    return data.toString();
  }

  /**
   * Colored export, panel-aware. For the circular panel each piece is the true intersection of the
   * piece shape with the inner disc: the outline is trimmed at the circle and the gaps are bridged
   * along the circle boundary, so the filled shapes never extend outside the puzzle circle. Slivers
   * are not drawn: they are part of the frame ring, which the preview fills in the frame color.
   */
  public String exportSvgColored(
      double frame,
      double rad,
      TileShape shape,
      double frameCorner,
      double coloringSeed,
      PanelShape panel,
      double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return exportSvgColored(frame, rad, shape, frameCorner, coloringSeed);
    }
    double outerR = diameter / 2.0;
    double innerR = Math.max(0, outerR - frame);
    double cx = gridCenterX(frame, rad);
    double cy = gridCenterY(frame, rad);
    StringBuilder data = new StringBuilder(svgHeaderCircle(cx, cy, outerR, diameter));
    // Colours are assigned over ALL pieces (as in the frontend preview), then
    // pieces outside the disc are simply not emitted — so the remaining pieces
    // keep the exact colourway shown on screen.
    List<String> colors = assignPieceColors(frame, rad);
    List<List<Loop>> loops = keptLoops(frame, rad, shape, diameter);
    for (int i = 0; i < loops.size(); i++) {
      if (loops.get(i).isEmpty()) {
        continue; // outside the disc, or only slivers
      }
      data.append("<path fill=\"")
          .append(colors.get(i))
          .append("\" stroke=\"")
          .append(BARK_BROWN)
          .append("\" stroke-width=\"")
          .append(Svg.fmt(rad / 20.0))
          .append("\" d=\"")
          .append(loopsSvg(loops.get(i)))
          .append("\"></path>");
    }
    data.append(coloredCirclePanelFrameElements(cx, cy, outerR, innerR, frame));
    data.append("</svg>");
    return data.toString();
  }

  /** Bark Brown inner + outer ring edges for the coloured circular solution sheet. */
  private String coloredCirclePanelFrameElements(
      double cx, double cy, double outerR, double innerR, double frame) {
    StringBuilder sb = new StringBuilder();
    if (frame > 0) {
      sb.append(coloredFrameElement(circleFramePath(cx, cy, innerR)));
    }
    sb.append(coloredFrameElement(circleFramePath(cx, cy, outerR)));
    return sb.toString();
  }

  /**
   * The number of physical pieces that the laser cuts. On a square panel this is {@link
   * #npieces()}. On a circular panel the pieces are trimmed to the disc (as in {@link
   * #exportSvgColored(double, double, TileShape, double, double, PanelShape, double)}): a piece
   * that lies outside the disc is not cut, a piece that the disc edge cuts into separate parts
   * counts once for each part, and slivers (part of the frame ring) do not count.
   */
  public int pieceCount(
      double frame, double rad, TileShape shape, PanelShape panel, double diameter) {
    if (panel != PanelShape.CIRCLE) {
      return npieces();
    }
    int count = 0;
    for (List<Loop> piece : keptLoops(frame, rad, shape, diameter)) {
      count += piece.size();
    }
    return count;
  }

  /**
   * Shoelace sign over the piece's arc-chain start points. Positive means the outline runs in the
   * SVG positive-angle (sweep = 1) direction, which is the direction disc-boundary bridges must
   * follow to enclose the same interior.
   */
  private static double pieceWinding(List<Arc> arcs) {
    double s = 0;
    int n = arcs.size();
    for (int i = 0; i < n; i++) {
      Arc a = arcs.get(i);
      Arc b = arcs.get((i + 1) % n);
      s += a.spx() * b.spy() - b.spx() * a.spy();
    }
    return s;
  }

  /**
   * Builds the closed outline(s) of a trimmed piece (piece ∩ disc). The kept segments are grouped
   * into contiguous runs; each run's exit point is joined along the disc boundary to the <em>next
   * entry point around the circle</em> in the winding direction (Weiler–Atherton pairing — a
   * fractal piece can cross the boundary many times, so pairing runs in traversal order would
   * bridge the wrong way around the disc). The intersection may split into several loops.
   */
  private static List<Loop> trimmedLoops(
      List<DiscClipper.Seg> segs, double cx, double cy, double r, int sweep) {
    // Group contiguous segments into runs.
    List<List<DiscClipper.Seg>> runs = new ArrayList<List<DiscClipper.Seg>>();
    List<DiscClipper.Seg> run = new ArrayList<DiscClipper.Seg>();
    for (DiscClipper.Seg s : segs) {
      if (!run.isEmpty()) {
        DiscClipper.Seg prev = run.get(run.size() - 1);
        if (!near(prev.ex, prev.ey, s.sx, s.sy)) {
          runs.add(run);
          run = new ArrayList<DiscClipper.Seg>();
        }
      }
      run.add(s);
    }
    runs.add(run);
    // The outline is closed, so if the last run flows into the first they are
    // one run that happens to wrap around the traversal start.
    if (runs.size() > 1) {
      List<DiscClipper.Seg> first = runs.get(0);
      List<DiscClipper.Seg> last = runs.get(runs.size() - 1);
      DiscClipper.Seg le = last.get(last.size() - 1);
      DiscClipper.Seg fs = first.get(0);
      if (near(le.ex, le.ey, fs.sx, fs.sy)) {
        last.addAll(first);
        runs.set(0, last);
        runs.remove(runs.size() - 1);
      }
    }
    List<Loop> loops = new ArrayList<Loop>();
    boolean[] used = new boolean[runs.size()];
    for (int start = 0; start < runs.size(); start++) {
      if (used[start]) {
        continue;
      }
      List<DiscClipper.Seg> loop = new ArrayList<DiscClipper.Seg>();
      List<DiscClipper.Seg> sr = runs.get(start);
      double loopX = sr.get(0).sx, loopY = sr.get(0).sy;
      int cur = start;
      while (true) {
        used[cur] = true;
        List<DiscClipper.Seg> cr = runs.get(cur);
        loop.addAll(cr);
        DiscClipper.Seg end = cr.get(cr.size() - 1);
        if (near(end.ex, end.ey, loopX, loopY)) {
          break; // loop closed on the piece outline itself
        }
        // Bridge along the circle to the closest entry point in the
        // winding direction; that may be this loop's own start.
        double exitAng = StrictMath.atan2(end.ey - cy, end.ex - cx);
        int next = -1;
        double best = Double.MAX_VALUE;
        for (int j = 0; j < runs.size(); j++) {
          if (used[j] && j != start) {
            continue;
          }
          DiscClipper.Seg js = runs.get(j).get(0);
          double entryAng = StrictMath.atan2(js.sy - cy, js.sx - cx);
          double delta = sweep == 1 ? entryAng - exitAng : exitAng - entryAng;
          while (delta <= 0) {
            delta += 2 * Math.PI;
          }
          while (delta > 2 * Math.PI) {
            delta -= 2 * Math.PI;
          }
          if (delta < best) {
            best = delta;
            next = j;
          }
        }
        DiscClipper.Seg ns = runs.get(next).get(0);
        int large = best > Math.PI ? 1 : 0;
        loop.add(DiscClipper.Seg.bridge(end.ex, end.ey, ns.sx, ns.sy, r, large, sweep, cx, cy));
        if (next == start) {
          break; // bridged back to the loop start
        }
        cur = next;
      }
      loops.add(new Loop(loop));
    }
    return loops;
  }

  /** Splits every loop at its thin necks (see {@link #NECK_MM}) until no loop has a neck. */
  private static List<Loop> splitNecks(List<Loop> loops, double cx, double cy, double r) {
    List<Loop> out = new ArrayList<Loop>();
    Deque<Loop> todo = new ArrayDeque<Loop>(loops);
    while (!todo.isEmpty()) {
      Loop loop = todo.removeFirst();
      Loop[] parts = loop.onDiscEdge ? splitAtNeck(loop, cx, cy, r) : null;
      if (parts == null) {
        out.add(loop);
      } else {
        todo.addFirst(parts[1]);
        todo.addFirst(parts[0]);
      }
    }
    return out;
  }

  /**
   * Finds the first point P of the outline (an outward bulge of a tile arc, or a corner) that is
   * less than {@link #NECK_MM} inside the disc edge, where the loop's own bridge passes the point Q
   * on the edge next to P. Returns the two loops on each side of the cut P-Q, or null.
   */
  static Loop[] splitAtNeck(Loop loop, double cx, double cy, double r) {
    List<DiscClipper.Seg> segs = loop.segs;
    int n = segs.size();
    for (int i = 0; i < n; i++) {
      DiscClipper.Seg s = segs.get(i);
      if (s.bridge) {
        continue;
      }
      // Candidate points on s: its start (a corner) and the outward bulge of an arc.
      double[][] cands = new double[2][];
      DiscClipper.Seg prev = segs.get((i + n - 1) % n);
      if (!prev.bridge && isLocalFarthest(prev, s, cx, cy)) {
        cands[0] = new double[] {s.sx, s.sy, -1};
      }
      if (s.isArc) {
        double t = bulgeParam(s, cx, cy);
        if (t > 1e-6 && t < 1 - 1e-6) {
          double[] pt = arcPoint(s, t);
          cands[1] = new double[] {pt[0], pt[1], t};
        }
      }
      for (double[] c : cands) {
        if (c == null) {
          continue;
        }
        double dist = StrictMath.hypot(c[0] - cx, c[1] - cy);
        double gap = r - dist;
        if (gap <= 1e-9 || gap >= NECK_MM) {
          continue;
        }
        double qx = cx + (c[0] - cx) * r / dist;
        double qy = cy + (c[1] - cy) * r / dist;
        for (int k = 0; k < n; k++) {
          DiscClipper.Seg b = segs.get(k);
          if (!b.bridge || !bridgeCovers(b, qx, qy, cx, cy)) {
            continue;
          }
          return cut(segs, i, c, k, qx, qy, cx, cy, r);
        }
      }
    }
    return null;
  }

  /** True if the shared corner of a then b is farther from the disc centre than both neighbours. */
  private static boolean isLocalFarthest(
      DiscClipper.Seg a, DiscClipper.Seg b, double cx, double cy) {
    double d = StrictMath.hypot(b.sx - cx, b.sy - cy);
    double[] before = a.isArc ? arcPoint(a, 0.98) : lerpPoint(a, 0.98);
    double[] after = b.isArc ? arcPoint(b, 0.02) : lerpPoint(b, 0.02);
    return StrictMath.hypot(before[0] - cx, before[1] - cy) < d
        && StrictMath.hypot(after[0] - cx, after[1] - cy) < d;
  }

  private static double[] lerpPoint(DiscClipper.Seg s, double t) {
    return new double[] {s.sx + (s.ex - s.sx) * t, s.sy + (s.ey - s.sy) * t};
  }

  /** Signed angle span of an arc segment in its sweep direction. */
  private static double arcSpan(DiscClipper.Seg s) {
    double a0 = StrictMath.atan2(s.sy - s.cy, s.sx - s.cx);
    double a1 = StrictMath.atan2(s.ey - s.cy, s.ex - s.cx);
    double d = a1 - a0;
    if (s.sweep == 1) {
      while (d <= 0) {
        d += 2 * Math.PI;
      }
    } else {
      while (d >= 0) {
        d -= 2 * Math.PI;
      }
    }
    if (s.large == 0 && Math.abs(d) > Math.PI + 1e-9) {
      d = d > 0 ? d - 2 * Math.PI : d + 2 * Math.PI;
    }
    return d;
  }

  /** The point at parameter t (0 = start, 1 = end) of an arc segment. */
  private static double[] arcPoint(DiscClipper.Seg s, double t) {
    double a0 = StrictMath.atan2(s.sy - s.cy, s.sx - s.cx);
    double a = a0 + arcSpan(s) * t;
    return new double[] {s.cx + s.r * StrictMath.cos(a), s.cy + s.r * StrictMath.sin(a)};
  }

  /** Parameter of the arc point farthest from the disc centre (-1 if the arc has no such bulge). */
  private static double bulgeParam(DiscClipper.Seg s, double cx, double cy) {
    double dir = StrictMath.atan2(s.cy - cy, s.cx - cx);
    double a0 = StrictMath.atan2(s.sy - s.cy, s.sx - s.cx);
    double span = arcSpan(s);
    double off = dir - a0;
    if (span > 0) {
      while (off < 0) {
        off += 2 * Math.PI;
      }
      while (off >= 2 * Math.PI) {
        off -= 2 * Math.PI;
      }
      return off <= span ? off / span : -1;
    }
    while (off > 0) {
      off -= 2 * Math.PI;
    }
    while (off <= -2 * Math.PI) {
      off += 2 * Math.PI;
    }
    return off >= span ? off / span : -1;
  }

  /** True if the point q on the disc edge is inside the bridge, not near its ends. */
  private static boolean bridgeCovers(
      DiscClipper.Seg b, double qx, double qy, double cx, double cy) {
    double span = arcSpan(b);
    double a0 = StrictMath.atan2(b.sy - cy, b.sx - cx);
    double aq = StrictMath.atan2(qy - cy, qx - cx);
    double off = aq - a0;
    if (span > 0) {
      while (off < 0) {
        off += 2 * Math.PI;
      }
      while (off >= 2 * Math.PI) {
        off -= 2 * Math.PI;
      }
    } else {
      while (off > 0) {
        off -= 2 * Math.PI;
      }
      while (off <= -2 * Math.PI) {
        off += 2 * Math.PI;
      }
    }
    double t = off / span;
    double margin = 0.01 / (b.r * Math.abs(span)); // 0.01 mm from each end
    return t > margin && t < 1 - margin;
  }

  /** A bridge part from (sx, sy) to (ex, ey), in the sweep direction of b. */
  private static DiscClipper.Seg bridgePart(
      DiscClipper.Seg b, double sx, double sy, double ex, double ey, double cx, double cy) {
    double a0 = StrictMath.atan2(sy - cy, sx - cx);
    double a1 = StrictMath.atan2(ey - cy, ex - cx);
    double d = b.sweep == 1 ? a1 - a0 : a0 - a1;
    while (d <= 0) {
      d += 2 * Math.PI;
    }
    return DiscClipper.Seg.bridge(sx, sy, ex, ey, b.r, d > Math.PI ? 1 : 0, b.sweep, cx, cy);
  }

  /**
   * Cuts the loop from P (candidate c on segment i: its start, or the bulge at parameter c[2]) to Q
   * on bridge k. Returns the two new loops.
   */
  private static Loop[] cut(
      List<DiscClipper.Seg> segs,
      int i,
      double[] c,
      int k,
      double qx,
      double qy,
      double cx,
      double cy,
      double r) {
    int n = segs.size();
    double px = c[0], py = c[1];
    // The loop as a cycle that starts at P: [P ... B1] Q [B2 ... P].
    List<DiscClipper.Seg> fromP = new ArrayList<DiscClipper.Seg>();
    DiscClipper.Seg s = segs.get(i);
    DiscClipper.Seg tail = null; // the part of s before P, added at the end
    if (c[2] < 0) {
      fromP.add(s);
    } else {
      fromP.add(DiscClipper.Seg.arc(px, py, s.ex, s.ey, s.r, s.sweep, s.cx, s.cy));
      tail = DiscClipper.Seg.arc(s.sx, s.sy, px, py, s.r, s.sweep, s.cx, s.cy);
    }
    for (int j = (i + 1) % n; j != i; j = (j + 1) % n) {
      fromP.add(segs.get(j));
    }
    if (tail != null) {
      fromP.add(tail);
    }
    // Index of the bridge k in fromP.
    int kb = (k - i + n) % n;
    DiscClipper.Seg b = fromP.get(kb);
    List<DiscClipper.Seg> first = new ArrayList<DiscClipper.Seg>(fromP.subList(0, kb));
    first.add(bridgePart(b, b.sx, b.sy, qx, qy, cx, cy));
    first.add(DiscClipper.Seg.line(qx, qy, px, py));
    List<DiscClipper.Seg> second = new ArrayList<DiscClipper.Seg>();
    second.add(bridgePart(b, qx, qy, b.ex, b.ey, cx, cy));
    second.addAll(fromP.subList(kb + 1, fromP.size()));
    second.add(DiscClipper.Seg.line(px, py, qx, qy));
    return new Loop[] {new Loop(first), new Loop(second)};
  }
}
