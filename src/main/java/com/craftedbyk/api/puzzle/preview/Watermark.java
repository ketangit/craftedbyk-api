package com.craftedbyk.api.puzzle.preview;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The craftedbyk.com watermark: the text tiled at -30 degrees over the full image, and the header
 * artwork (wordmark, sliced K, spark) as a corner mark. All parts are paths from {@code
 * resources/watermark} (see its README); no font is used at run time.
 */
final class Watermark {

  static final Color WHITE_30 = new Color(255, 255, 255, 77);
  static final Color ESPRESSO_30 = new Color(0x3B, 0x24, 0x18, 77);
  static final Color CREAM_85 = new Color(0xF6, 0xEF, 0xE6, 217);
  static final double ANGLE_DEG = -30;

  /** The text is this fraction of the image width. */
  static final double TEXT_WIDTH_FRACTION = 0.3;

  /** The corner mark is this fraction of the image width. */
  static final double MARK_WIDTH_FRACTION = 0.28;

  private static final Resource TEXT = Resource.load("craftedbyk-com.path");
  private static final List<Resource> MARK =
      List.of(
          Resource.load("header-wordmark.path"),
          Resource.load("header-k-sliced.path"),
          Resource.load("header-spark.path"));

  private Watermark() {}

  /**
   * Draws the watermark over an image of the given size, in pixel coordinates. The tiled text stays
   * inside {@code panel} (the puzzle outline), so transparent corners stay clean.
   */
  static void draw(Graphics2D g, int width, int height, java.awt.Shape panel) {
    AffineTransform saved = g.getTransform();
    java.awt.Shape savedClip = g.getClip();
    g.clip(panel);
    tiles(g, width, height);
    g.setTransform(saved);
    g.setClip(savedClip);
    cornerMark(g, width, height);
    g.setTransform(saved);
  }

  private static void tiles(Graphics2D g, int width, int height) {
    double textWidth = width * TEXT_WIDTH_FRACTION;
    double scale = textWidth / TEXT.width();
    double em = 1000 * scale;
    double stepX = textWidth * 1.35;
    double stepY = em * 1.6;
    double reach = Math.hypot(width, height);

    g.rotate(Math.toRadians(ANGLE_DEG), width / 2.0, height / 2.0);
    BasicStroke outline =
        new BasicStroke((float) (em * 0.03), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    int rows = (int) Math.ceil(reach / stepY);
    int cols = (int) Math.ceil(reach / stepX) + 1;
    for (int row = -rows; row <= rows; row++) {
      double y = height / 2.0 + row * stepY;
      double shift = (row & 1) == 0 ? 0 : stepX / 2;
      for (int col = -cols; col <= cols; col++) {
        double x = width / 2.0 + col * stepX + shift - textWidth / 2;
        AffineTransform t = new AffineTransform(scale, 0, 0, scale, x, y + em * 0.35);
        java.awt.Shape s = t.createTransformedShape(TEXT.path());
        g.setColor(WHITE_30);
        g.fill(s);
        g.setColor(ESPRESSO_30);
        g.setStroke(outline);
        g.draw(s);
      }
    }
  }

  private static void cornerMark(Graphics2D g, int width, int height) {
    Rectangle2D bounds = null;
    for (Resource r : MARK) {
      Rectangle2D b = r.path().getBounds2D();
      bounds = bounds == null ? b : bounds.createUnion(b);
    }
    double markWidth = width * MARK_WIDTH_FRACTION;
    double scale = markWidth / bounds.getWidth();
    double markHeight = bounds.getHeight() * scale;
    double pad = markHeight * 0.35;
    double margin = width * 0.02;
    double plateW = markWidth + 2 * pad;
    double plateH = markHeight + 2 * pad;
    double plateX = width - margin - plateW;
    double plateY = height - margin - plateH;

    g.setColor(CREAM_85);
    g.fill(new RoundRectangle2D.Double(plateX, plateY, plateW, plateH, pad, pad));
    AffineTransform t = new AffineTransform();
    t.translate(plateX + pad, plateY + pad);
    t.scale(scale, scale);
    t.translate(-bounds.getX(), -bounds.getY());
    for (Resource r : MARK) {
      g.setColor(r.fill());
      g.fill(t.createTransformedShape(r.path()));
    }
  }

  /** One path resource: a {@code # key value} first line, then the path data. */
  private record Resource(Path2D.Double path, double width, Color fill) {

    static Resource load(String name) {
      String text;
      try (InputStream in = Watermark.class.getResourceAsStream("/watermark/" + name)) {
        if (in == null) throw new IllegalStateException("missing resource watermark/" + name);
        text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      int nl = text.indexOf('\n');
      String[] head = text.substring(0, nl).trim().split("\\s+");
      Path2D.Double path = SvgPath.parse(text.substring(nl + 1).trim());
      double width = head[1].equals("width") ? Double.parseDouble(head[2]) : 0;
      Color fill = head[1].equals("fill") ? Color.decode(head[2]) : null;
      return new Resource(path, width, fill);
    }
  }
}
