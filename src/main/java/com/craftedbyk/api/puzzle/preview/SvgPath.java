package com.craftedbyk.api.puzzle.preview;

import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;

/**
 * Parses SVG path data into a Java 2D {@link Path2D}. It reads the commands that the generator and
 * the watermark resources use: {@code M L H V Q C A Z}, absolute and relative. Arcs are converted
 * from the SVG endpoint form to the center form (SVG 1.1, appendix F.6).
 */
public final class SvgPath {

  private final String d;
  private int pos;

  private SvgPath(String d) {
    this.d = d;
  }

  public static Path2D.Double parse(String d) {
    return new SvgPath(d).run();
  }

  private Path2D.Double run() {
    Path2D.Double p = new Path2D.Double(Path2D.WIND_NON_ZERO);
    double x = 0;
    double y = 0;
    double startX = 0;
    double startY = 0;
    char cmd = 0;
    while (true) {
      skipSeparators();
      if (pos >= d.length()) break;
      char c = d.charAt(pos);
      if (Character.isLetter(c)) {
        cmd = c;
        pos++;
      } else if (cmd == 0) {
        throw new IllegalArgumentException("path data must start with a command");
      }
      boolean rel = Character.isLowerCase(cmd);
      double ox = rel ? x : 0;
      double oy = rel ? y : 0;
      switch (Character.toUpperCase(cmd)) {
        case 'M' -> {
          x = ox + number();
          y = oy + number();
          p.moveTo(x, y);
          startX = x;
          startY = y;
          cmd = rel ? 'l' : 'L'; // later pairs are implicit line-to
        }
        case 'L' -> {
          x = ox + number();
          y = oy + number();
          p.lineTo(x, y);
        }
        case 'H' -> {
          x = ox + number();
          p.lineTo(x, y);
        }
        case 'V' -> {
          y = oy + number();
          p.lineTo(x, y);
        }
        case 'Q' -> {
          double x1 = ox + number();
          double y1 = oy + number();
          x = ox + number();
          y = oy + number();
          p.quadTo(x1, y1, x, y);
        }
        case 'C' -> {
          double x1 = ox + number();
          double y1 = oy + number();
          double x2 = ox + number();
          double y2 = oy + number();
          x = ox + number();
          y = oy + number();
          p.curveTo(x1, y1, x2, y2, x, y);
        }
        case 'A' -> {
          double rx = number();
          double ry = number();
          double angle = number();
          boolean large = flag();
          boolean sweep = flag();
          double nx = ox + number();
          double ny = oy + number();
          arcTo(p, x, y, rx, ry, angle, large, sweep, nx, ny);
          x = nx;
          y = ny;
        }
        case 'Z' -> {
          p.closePath();
          x = startX;
          y = startY;
        }
        default -> throw new IllegalArgumentException("unsupported path command " + cmd);
      }
    }
    return p;
  }

  private static void arcTo(
      Path2D.Double p,
      double x0,
      double y0,
      double rx,
      double ry,
      double angleDeg,
      boolean large,
      boolean sweep,
      double x,
      double y) {
    if (x0 == x && y0 == y) return;
    rx = StrictMath.abs(rx);
    ry = StrictMath.abs(ry);
    if (rx == 0 || ry == 0) {
      p.lineTo(x, y);
      return;
    }
    double phi = StrictMath.toRadians(angleDeg % 360);
    double cos = StrictMath.cos(phi);
    double sin = StrictMath.sin(phi);
    double dx2 = (x0 - x) / 2;
    double dy2 = (y0 - y) / 2;
    double x1 = cos * dx2 + sin * dy2;
    double y1 = -sin * dx2 + cos * dy2;
    double lambda = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry);
    if (lambda > 1) {
      double s = StrictMath.sqrt(lambda);
      rx *= s;
      ry *= s;
    }
    double num = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1;
    double den = rx * rx * y1 * y1 + ry * ry * x1 * x1;
    double coef = StrictMath.sqrt(StrictMath.max(0, num / den)) * (large == sweep ? -1 : 1);
    double cx1 = coef * (rx * y1 / ry);
    double cy1 = coef * -(ry * x1 / rx);
    double cx = cos * cx1 - sin * cy1 + (x0 + x) / 2;
    double cy = sin * cx1 + cos * cy1 + (y0 + y) / 2;
    double theta1 = angle(1, 0, (x1 - cx1) / rx, (y1 - cy1) / ry);
    double delta = angle((x1 - cx1) / rx, (y1 - cy1) / ry, (-x1 - cx1) / rx, (-y1 - cy1) / ry);
    if (!sweep && delta > 0) delta -= 2 * StrictMath.PI;
    if (sweep && delta < 0) delta += 2 * StrictMath.PI;
    // Arc2D angles run counter-clockwise in a y-up frame; SVG is y-down, so the signs flip.
    Arc2D.Double arc =
        new Arc2D.Double(
            cx - rx,
            cy - ry,
            2 * rx,
            2 * ry,
            -StrictMath.toDegrees(theta1),
            -StrictMath.toDegrees(delta),
            Arc2D.OPEN);
    AffineTransform t = AffineTransform.getRotateInstance(phi, cx, cy);
    p.append(t.createTransformedShape(arc).getPathIterator(null), true);
  }

  private static double angle(double ux, double uy, double vx, double vy) {
    return StrictMath.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
  }

  private void skipSeparators() {
    while (pos < d.length()) {
      char c = d.charAt(pos);
      if (c == ',' || Character.isWhitespace(c)) pos++;
      else break;
    }
  }

  private boolean flag() {
    skipSeparators();
    if (pos >= d.length()) throw new IllegalArgumentException("arc flag missing");
    char c = d.charAt(pos++);
    if (c == '0') return false;
    if (c == '1') return true;
    throw new IllegalArgumentException("arc flag must be 0 or 1");
  }

  private double number() {
    skipSeparators();
    int start = pos;
    if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) pos++;
    boolean dot = false;
    boolean exp = false;
    while (pos < d.length()) {
      char c = d.charAt(pos);
      if (Character.isDigit(c)) {
        pos++;
      } else if (c == '.' && !dot && !exp) {
        dot = true;
        pos++;
      } else if ((c == 'e' || c == 'E') && !exp) {
        exp = true;
        pos++;
        if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) pos++;
      } else {
        break;
      }
    }
    if (start == pos) throw new IllegalArgumentException("number expected at " + start);
    return Double.parseDouble(d.substring(start, pos));
  }
}
