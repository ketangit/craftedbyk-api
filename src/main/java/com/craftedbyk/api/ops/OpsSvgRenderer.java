package com.craftedbyk.api.ops;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.preview.SvgPath;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import io.nayuki.qrcodegen.DataTooLongException;
import io.nayuki.qrcodegen.QrCode;
import io.nayuki.qrcodegen.QrSegment;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The laser operator's file: one SVG in millimetres that LightBurn opens directly. It has two parts
 * side by side, {@value #PART_GAP_MM} mm apart. Nothing is mirrored.
 *
 * <ul>
 *   <li><b>Bottom part</b> (left): the panel outline as a cut ({@code bottom-cut}), and the
 *       engraving ({@code bottom-engrave}, blue {@value #ENGRAVE_COLOR}, filled): the QR code of
 *       the {@code /r/<ref ID>} link, the K mark and the text craftedbyk.com ({@code
 *       resources/craftedbyk.svg}). The three are centered left to right, stacked with equal gaps,
 *       and the group is centered top to bottom. A puzzle without a ref ID (raw parameters, not a
 *       preset) has no QR code.
 *   <li><b>Top part</b> (right, group {@code top-part}): the filled pieces in the preview colors
 *       ({@code pieces-color}, the operator sets them to "Output off"), and the non-overlapping cut
 *       lines ({@code cut}, black, width 0.1).
 * </ul>
 *
 * LightBurn makes one layer for each color. The generator output is not changed; this class only
 * composes it.
 */
public final class OpsSvgRenderer {

  static final String ENGRAVE_COLOR = "#0000FF";
  static final double PART_GAP_MM = 4;

  /** Fixed sizes of the engraving on the bottom part. */
  static final double QR_MM = 48;

  static final double K_MARK_HEIGHT_MM = 42;
  static final double ITEM_GAP_MM = 10;

  /** Space kept free at the edge of a rectangular part. */
  static final double EDGE_MARGIN_MM = 10;

  /** On a small part the engraving gets smaller to fit, but the QR code stays this size or more. */
  static final double QR_MIN_MM = 25;

  /**
   * The QR code is always version 4 (33 x 33 modules) with error correction level Q (about 25 % of
   * the code can be damaged). Large modules engrave cleanly on plywood with a CO2 laser. The link
   * ({@code HTTPS://CRAFTEDBYK.COM/R/} and the 26-character ref ID, all in the alphanumeric set) is
   * 51 characters; version 4-Q holds 67.
   */
  static final int QR_VERSION = 4;

  static final QrCode.Ecc QR_ECC = QrCode.Ecc.QUARTILE;

  private static final String HEADER_END = "<defs />";
  private static final Pattern COLORED_PIECE =
      Pattern.compile("<path fill=\"(#[0-9A-Fa-f]{6})\"[^>]*? d=\"([^\"]*)\"></path>");
  private static final Pattern VIEW_BOX =
      Pattern.compile("viewBox=\"([-0-9.]+) ([-0-9.]+) ([0-9.]+) ([0-9.]+)\"");
  private static final Pattern WIDTH = Pattern.compile(" width=\"([0-9.]+)mm\"");

  private static final Art K_MARK = Art.load(List.of("k-mark-circle.path"));

  /** The text "craftedbyk.com" as laser outlines, in millimetres (its own size is used). */
  private static final Art WORDMARK = Art.loadSvg("/craftedbyk.svg");

  private OpsSvgRenderer() {}

  public static String render(GeneratedPuzzle puzzle, String refUrl) {
    String laser = puzzle.laserSvg();
    int headerEnd = laser.indexOf(HEADER_END);
    int laserEnd = laser.lastIndexOf("</svg>");
    Matcher vb = VIEW_BOX.matcher(laser);
    if (headerEnd < 0 || laserEnd < 0 || !vb.find() || vb.start() > headerEnd) {
      throw new IllegalStateException("unexpected laser SVG layout");
    }
    double vx = Double.parseDouble(vb.group(1));
    double vy = Double.parseDouble(vb.group(2));
    double vw = Double.parseDouble(vb.group(3));
    double vh = Double.parseDouble(vb.group(4));
    Part part = new Part(vx, vy, vw, vh, puzzle.spec().panelShape == PanelShape.CIRCLE);
    double totalWidth = 2 * vw + PART_GAP_MM;

    String header = laser.substring(0, headerEnd + HEADER_END.length());
    header =
        header
            .replace(
                vb.group(),
                "viewBox=\""
                    + fmt(vx)
                    + " "
                    + fmt(vy)
                    + " "
                    + fmt(totalWidth)
                    + " "
                    + fmt(vh)
                    + "\"")
            .replaceFirst(WIDTH.pattern(), " width=\"" + fmt(totalWidth) + "mm\"");

    StringBuilder svg = new StringBuilder(laser.length() * 3);
    svg.append(header);
    if (refUrl != null) svg.append("<desc>").append(escape(refUrl)).append("</desc>");

    // Bottom part: outline cut and engraving.
    svg.append(
            "<g id=\"bottom-cut\" fill=\"none\" stroke=\"black\" stroke-width=\"0.1\"><path d=\"")
        .append(puzzle.framePath())
        .append("\"></path></g>");
    svg.append(engraveGroup(part, refUrl));

    // Top part: the puzzle, moved to the right.
    svg.append("<g id=\"top-part\" transform=\"translate(")
        .append(fmt(vw + PART_GAP_MM))
        .append(" 0)\">");
    svg.append("<g id=\"pieces-color\" stroke=\"none\">");
    Matcher m = COLORED_PIECE.matcher(puzzle.coloredSvg());
    while (m.find()) {
      svg.append("<path fill=\"")
          .append(m.group(1))
          .append("\" d=\"")
          .append(m.group(2))
          .append("\"></path>");
    }
    svg.append("</g>");
    svg.append("<g id=\"cut\">");
    svg.append(laser, headerEnd + HEADER_END.length(), laserEnd);
    svg.append("</g></g></svg>");
    return svg.toString();
  }

  /** The bottom part: the canvas of the laser output, and the panel shape. */
  record Part(double x, double y, double width, double height, boolean circle) {
    double cx() {
      return x + width / 2;
    }

    double cy() {
      return y + height / 2;
    }

    /** Width and height of the free area for the engraving. */
    double freeWidth() {
      return circle ? Math.min(width, height) / Math.sqrt(2) : width - 2 * EDGE_MARGIN_MM;
    }

    double freeHeight() {
      return circle ? Math.min(width, height) / Math.sqrt(2) : height - 2 * EDGE_MARGIN_MM;
    }
  }

  /** The layout of the engraving, in millimetres: scale and the top of each item. */
  record Layout(double scale, double qrTop, double kTop, double wordTop, double height) {}

  static double wordmarkHeightMm() {
    return WORDMARK.bounds.getHeight();
  }

  static double wordmarkWidthMm() {
    return WORDMARK.bounds.getWidth();
  }

  static double kMarkWidthMm() {
    return K_MARK_HEIGHT_MM * K_MARK.bounds.getWidth() / K_MARK.bounds.getHeight();
  }

  static Layout layout(Part part) {
    return layout(part, true);
  }

  /** The layout with or without the QR code. Without it, {@code qrTop} is the top of the group. */
  static Layout layout(Part part, boolean withQr) {
    double qr = withQr ? QR_MM + ITEM_GAP_MM : 0;
    double height = qr + K_MARK_HEIGHT_MM + wordmarkHeightMm() + ITEM_GAP_MM;
    double width = Math.max(withQr ? QR_MM : 0, Math.max(kMarkWidthMm(), wordmarkWidthMm()));
    double scale = Math.min(1, Math.min(part.freeHeight() / height, part.freeWidth() / width));
    if (withQr) scale = Math.max(scale, QR_MIN_MM / QR_MM);
    double top = part.cy() - scale * height / 2;
    double kTop = top + scale * qr;
    double wordTop = kTop + scale * (K_MARK_HEIGHT_MM + ITEM_GAP_MM);
    return new Layout(scale, top, kTop, wordTop, scale * height);
  }

  static String engraveGroup(Part part, String refUrl) {
    Layout l = layout(part, refUrl != null);
    StringBuilder g = new StringBuilder();
    g.append("<g id=\"bottom-engrave\" fill=\"")
        .append(ENGRAVE_COLOR)
        .append("\" stroke=\"none\">");
    if (refUrl != null) {
      g.append("<path id=\"qr\" d=\"")
          .append(qrPath(refUrl, part.cx() - l.scale() * QR_MM / 2, l.qrTop(), l.scale() * QR_MM))
          .append("\"></path>");
    }
    g.append(
        art(
            "k-mark",
            K_MARK,
            part.cx(),
            l.kTop(),
            K_MARK_HEIGHT_MM * l.scale() / K_MARK.bounds.getHeight()));
    g.append(art("wordmark", WORDMARK, part.cx(), l.wordTop(), l.scale()));
    g.append("</g>");
    return g.toString();
  }

  /** One artwork, centered on {@code cx}, its top at {@code top}, scaled by {@code k}. */
  private static String art(String id, Art art, double cx, double top, double k) {
    Rectangle2D b = art.bounds;
    double e = cx - k * (b.getX() + b.getWidth() / 2);
    double f = top - k * b.getY();
    StringBuilder s = new StringBuilder();
    s.append("<g id=\"")
        .append(id)
        .append("\" transform=\"matrix(")
        .append(fmt(k))
        .append(" 0 0 ")
        .append(fmt(k))
        .append(' ')
        .append(fmt(e))
        .append(' ')
        .append(fmt(f))
        .append(")\"");
    if (art.evenOdd) s.append(" fill-rule=\"evenodd\"");
    s.append('>');
    for (int i = 0; i < art.paths.size(); i++) {
      s.append("<path ");
      String inner = art.transforms.get(i);
      if (!inner.isEmpty()) s.append("transform=\"").append(inner).append("\" ");
      s.append("d=\"").append(art.paths.get(i)).append("\"></path>");
    }
    return s.append("</g>").toString();
  }

  /**
   * The QR code of a link: version {@value #QR_VERSION}, level Q, mask chosen by the library.
   *
   * @throws IllegalArgumentException if the link does not fit (for example not upper case)
   */
  static QrCode qrCode(String text) {
    try {
      return QrCode.encodeSegments(
          QrSegment.makeSegments(text), QR_ECC, QR_VERSION, QR_VERSION, -1, false);
    } catch (DataTooLongException e) {
      throw new IllegalArgumentException("the link does not fit QR version " + QR_VERSION, e);
    }
  }

  /** The QR code as one path of module runs, {@code size} mm wide, top left at x0, y0. */
  static String qrPath(String text, double x0, double y0, double size) {
    QrCode qr = qrCode(text);
    int n = qr.size;
    double module = size / n;
    StringBuilder d = new StringBuilder();
    for (int y = 0; y < n; y++) {
      int x = 0;
      while (x < n) {
        if (!qr.getModule(x, y)) {
          x++;
          continue;
        }
        int run = x;
        while (run < n && qr.getModule(run, y)) run++;
        d.append('M')
            .append(fmt(x0 + x * module))
            .append(',')
            .append(fmt(y0 + y * module))
            .append('h')
            .append(fmt((run - x) * module))
            .append('v')
            .append(fmt(module))
            .append('h')
            .append(fmt(-(run - x) * module))
            .append('z');
        x = run;
      }
    }
    return d.toString();
  }

  static String fmt(double v) {
    if (v == Math.rint(v) && !Double.isInfinite(v)) return Long.toString(Math.round(v));
    String s = String.format(Locale.ROOT, "%.4f", v);
    int end = s.length();
    while (s.charAt(end - 1) == '0') end--;
    if (s.charAt(end - 1) == '.') end--;
    return s.substring(0, end);
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  /**
   * Artwork paths, each with its own SVG transform (empty: none), and their joint bounds after
   * those transforms. {@code evenOdd}: holes in letters are subpaths and stay open.
   */
  private record Art(
      List<String> paths, List<String> transforms, Rectangle2D bounds, boolean evenOdd) {

    private static final Pattern SVG_PATH = Pattern.compile("<path\\b([^>]*?)\\sd=\"([^\"]*)\"");
    private static final Pattern MATRIX = Pattern.compile("transform=\"matrix\\(([^)]*)\\)\"");

    /** Path resources from {@code resources/watermark} (see its README). */
    static Art load(List<String> names) {
      List<String> paths =
          names.stream()
              .map(name -> {
                String text = read("/watermark/" + name);
                return text.substring(text.indexOf('\n') + 1).trim();
              })
              .toList();
      List<String> none = paths.stream().map(p -> "").toList();
      return new Art(paths, none, bounds(paths, none), false);
    }

    /** The paths of an SVG file in mm units, with their {@code matrix(...)} transforms. */
    static Art loadSvg(String resource) {
      String text = read(resource);
      List<String> paths = new ArrayList<>();
      List<String> transforms = new ArrayList<>();
      Matcher m = SVG_PATH.matcher(text);
      while (m.find()) {
        Matcher t = MATRIX.matcher(m.group(1));
        transforms.add(t.find() ? "matrix(" + t.group(1) + ")" : "");
        paths.add(m.group(2));
      }
      if (paths.isEmpty()) throw new IllegalStateException("no path in " + resource);
      return new Art(List.copyOf(paths), List.copyOf(transforms), bounds(paths, transforms), true);
    }

    private static Rectangle2D bounds(List<String> paths, List<String> transforms) {
      Rectangle2D bounds = null;
      for (int i = 0; i < paths.size(); i++) {
        Shape shape = SvgPath.parse(paths.get(i));
        String t = transforms.get(i);
        if (!t.isEmpty()) {
          double[] v =
              Arrays.stream(t.substring(7, t.length() - 1).trim().split("[,\\s]+"))
                  .mapToDouble(Double::parseDouble)
                  .toArray();
          shape = new AffineTransform(v).createTransformedShape(shape);
        }
        Rectangle2D b = shape.getBounds2D();
        bounds = bounds == null ? b : bounds.createUnion(b);
      }
      return bounds;
    }

    private static String read(String resource) {
      try (InputStream in = OpsSvgRenderer.class.getResourceAsStream(resource)) {
        if (in == null) throw new IllegalStateException("missing resource " + resource);
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
