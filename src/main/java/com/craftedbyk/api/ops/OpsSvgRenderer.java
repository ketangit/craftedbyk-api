package com.craftedbyk.api.ops;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import io.nayuki.qrcodegen.QrCode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The laser operator's file: one SVG in millimetres that LightBurn opens directly. LightBurn makes
 * one layer for each color, so each part of the job has its own color:
 *
 * <ol>
 *   <li>{@code pieces-color}: the filled pieces in the preview colors (the COLORED export without
 *       its outlines). The operator sets these layers to "Output off", or uses them to print.
 *   <li>{@code qr-back}: the QR code of the {@code /ref} link, blue {@value #QR_COLOR}, centered on
 *       the panel and mirrored left to right. Engrave it on the back, flip the board left to right
 *       on the same jig, then cut: the QR then reads correctly from the back.
 *   <li>{@code cut}: the non-overlapping laser cut lines, black, width 0.1.
 * </ol>
 *
 * The generator output is not changed; this class only composes it.
 */
public final class OpsSvgRenderer {

  static final String QR_COLOR = "#0000FF";
  static final double QR_MAX_MM = 25;
  static final double QR_PANEL_FRACTION = 0.4;
  static final int QR_QUIET_MODULES = 2;

  private static final String HEADER_END = "<defs />";
  private static final Pattern COLORED_PIECE =
      Pattern.compile("<path fill=\"(#[0-9A-Fa-f]{6})\"[^>]*? d=\"([^\"]*)\"></path>");

  private OpsSvgRenderer() {}

  public static String render(GeneratedPuzzle puzzle, String refUrl) {
    String laser = puzzle.laserSvg();
    int headerEnd = laser.indexOf(HEADER_END);
    int laserEnd = laser.lastIndexOf("</svg>");
    if (headerEnd < 0 || laserEnd < 0) {
      throw new IllegalStateException("unexpected laser SVG layout");
    }
    headerEnd += HEADER_END.length();

    StringBuilder svg = new StringBuilder(laser.length() * 3);
    svg.append(laser, 0, headerEnd);
    svg.append("<desc>").append(escape(refUrl)).append("</desc>");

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

    svg.append(qrGroup(puzzle.spec(), refUrl));

    svg.append("<g id=\"cut\">");
    svg.append(laser, headerEnd, laserEnd);
    svg.append("</g></svg>");
    return svg.toString();
  }

  /** Side length of the QR code (with its quiet zone) in millimetres. */
  static double qrSizeMm(PuzzleSpec spec) {
    return Math.min(QR_MAX_MM, QR_PANEL_FRACTION * Math.min(spec.widthMm(), spec.heightMm()));
  }

  /**
   * The QR code as one filled path, centered on the panel. The panel center is the grid center for
   * both panel shapes. The group mirrors the code about the vertical center line.
   */
  static String qrGroup(PuzzleSpec spec, String text) {
    QrCode qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
    int n = qr.size;
    double size = qrSizeMm(spec);
    double module = size / (n + 2 * QR_QUIET_MODULES);
    double cx = spec.frame + spec.ncols * spec.tileRadius;
    double cy = spec.frame + spec.nrows * spec.tileRadius;
    double x0 = cx - size / 2 + QR_QUIET_MODULES * module;
    double y0 = cy - size / 2 + QR_QUIET_MODULES * module;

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
    return "<g id=\"qr-back\" transform=\"translate("
        + fmt(2 * cx)
        + " 0) scale(-1 1)\"><path fill=\""
        + QR_COLOR
        + "\" stroke=\"none\" d=\""
        + d
        + "\"></path></g>";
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
}
