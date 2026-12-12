package com.craftedbyk.api.puzzle.preview;

import com.craftedbyk.api.puzzle.generator.CircleFractalJigsaw;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOInvalidTreeException;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

/**
 * The customer preview: the colored puzzle as a PNG with the craftedbyk.com watermark burned into
 * the pixels. The browser gets only this image, never the piece geometry. The output depends only
 * on the puzzle and the width, so the same ref ID always gives the same bytes.
 */
public final class PreviewRenderer {

  /** The only widths: 480 for shop cards, 1200 for the full view. */
  public static final Set<Integer> WIDTHS = Set.of(480, 1200);

  static final Color BARK_BROWN = Color.decode(CircleFractalJigsaw.BARK_BROWN);

  private static final Pattern VIEW_BOX = Pattern.compile("viewBox=\"([^\"]+)\"");
  private static final Pattern PATH =
      Pattern.compile(
          "<path fill=\"([^\"]+)\" stroke=\"([^\"]+)\" stroke-width=\"([^\"]+)\" d=\"([^\"]*)\">");

  private PreviewRenderer() {}

  public static byte[] render(GeneratedPuzzle puzzle, int widthPx, String sourceUrl) {
    if (!WIDTHS.contains(widthPx)) throw new IllegalArgumentException("width not allowed");
    String svg = puzzle.coloredSvg();
    Matcher vb = VIEW_BOX.matcher(svg);
    if (!vb.find()) throw new IllegalStateException("colored SVG has no viewBox");
    String[] v = vb.group(1).trim().split("\\s+");
    double minX = Double.parseDouble(v[0]);
    double minY = Double.parseDouble(v[1]);
    double vbW = Double.parseDouble(v[2]);
    double vbH = Double.parseDouble(v[3]);
    int width = widthPx;
    int height = (int) Math.round(widthPx * vbH / vbW);

    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      var pixels = g.getTransform();

      g.scale(width / vbW, height / vbH);
      g.translate(-minX, -minY);
      // The frame or backing under the pieces, as on the website preview.
      Path2D.Double frame = SvgPath.parse(puzzle.framePath());
      java.awt.Shape panel = g.getTransform().createTransformedShape(frame);
      g.setColor(BARK_BROWN);
      g.fill(frame);
      Matcher m = PATH.matcher(svg);
      while (m.find()) {
        Path2D.Double shape = SvgPath.parse(m.group(4));
        if (!"none".equals(m.group(1))) {
          g.setColor(Color.decode(m.group(1)));
          g.fill(shape);
        }
        if (!"none".equals(m.group(2))) {
          g.setColor(color(m.group(2)));
          g.setStroke(
              new BasicStroke(
                  Float.parseFloat(m.group(3)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g.draw(shape);
        }
      }

      g.setTransform(pixels);
      Watermark.draw(g, width, height, panel);
    } finally {
      g.dispose();
    }
    return png(image, sourceUrl);
  }

  private static Color color(String value) {
    return "black".equals(value) ? Color.BLACK : Color.decode(value);
  }

  /** PNG with {@code tEXt} chunks; no time chunk, so the bytes do not change between runs. */
  private static byte[] png(BufferedImage image, String sourceUrl) {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
    try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
      IIOMetadata meta =
          writer.getDefaultImageMetadata(
              ImageTypeSpecifier.createFromRenderedImage(image), writer.getDefaultWriteParam());
      IIOMetadataNode text = new IIOMetadataNode("tEXt");
      text.appendChild(textEntry("Copyright", "craftedbyk.com"));
      text.appendChild(textEntry("Source", sourceUrl));
      IIOMetadataNode root = new IIOMetadataNode("javax_imageio_png_1.0");
      root.appendChild(text);
      meta.mergeTree("javax_imageio_png_1.0", root);
      writer.setOutput(out);
      writer.write(new IIOImage(image, null, meta));
      out.flush();
      return bytes.toByteArray();
    } catch (IIOInvalidTreeException e) {
      throw new IllegalStateException(e);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      writer.dispose();
    }
  }

  private static IIOMetadataNode textEntry(String key, String value) {
    IIOMetadataNode e = new IIOMetadataNode("tEXtEntry");
    e.setAttribute("keyword", key);
    e.setAttribute("value", value);
    return e;
  }
}
