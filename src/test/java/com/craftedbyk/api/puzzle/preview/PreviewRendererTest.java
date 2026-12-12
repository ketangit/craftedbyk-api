package com.craftedbyk.api.puzzle.preview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PreviewRendererTest {

  private static final String URL = "https://craftedbyk.com/ref?test";
  private static final PuzzleSpec SQUARE =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
  private static final PuzzleSpec WIDE =
      new PuzzleSpec(7, false, 12, 6, 6, 6, 4, 4, 12, TileShape.OCTAGONAL);
  private static final PuzzleSpec CIRCLE =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR, PanelShape.CIRCLE, 110);

  private static byte[] render(PuzzleSpec spec, int width) throws IOException {
    byte[] png = PreviewRenderer.render(new PuzzleService().generate(spec), width, URL);
    // Set -Dpreview.samples=<folder> to look at the images.
    String dir = System.getProperty("preview.samples");
    if (dir != null) {
      Files.createDirectories(Path.of(dir));
      Files.write(
          Path.of(
              dir, spec.panelShape + "-" + spec.ncols + "x" + spec.nrows + "-" + width + ".png"),
          png);
    }
    return png;
  }

  private static BufferedImage image(byte[] png) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(png));
  }

  @Test
  void sizeFollowsThePanel() throws IOException {
    assertThat(image(render(SQUARE, 1200)).getWidth()).isEqualTo(1200);
    assertThat(image(render(SQUARE, 1200)).getHeight()).isEqualTo(1200);
    BufferedImage wide = image(render(WIDE, 480));
    assertThat(wide.getWidth()).isEqualTo(480);
    assertThat(wide.getHeight()).isEqualTo(Math.round(480 * (6 * 12 + 12) / (12 * 12 + 12.0)));
    assertThat(image(render(CIRCLE, 480)).getHeight()).isEqualTo(480);
  }

  @Test
  void sameInputGivesSameBytes() throws IOException {
    assertThat(render(CIRCLE, 1200)).isEqualTo(render(CIRCLE, 1200));
  }

  @Test
  void onlyTheTwoWidths() {
    assertThatThrownBy(() -> render(SQUARE, 2000)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void hasTheTextChunks() throws IOException {
    String raw = new String(render(SQUARE, 480), StandardCharsets.ISO_8859_1);
    assertThat(raw).contains("tEXtCopyright\0craftedbyk.com");
    assertThat(raw).contains("tEXtSource\0" + URL);
    assertThat(raw).doesNotContain("tIME");
  }

  @Test
  void watermarkChangesThePixels() throws IOException {
    BufferedImage img = image(render(SQUARE, 1200));
    // The corner plate is cream at the bottom right; pieces are never cream.
    int plate = img.getRGB(img.getWidth() - 40, img.getHeight() - 40);
    assertThat((plate >>> 24) & 0xff).isGreaterThan(200);
    int r = (plate >> 16) & 0xff;
    int g = (plate >> 8) & 0xff;
    int b = plate & 0xff;
    assertThat(r).isGreaterThan(200);
    assertThat(g).isGreaterThan(190);
    assertThat(b).isGreaterThan(180);
  }

  @Test
  void circleCornersAreTransparent() throws IOException {
    BufferedImage img = image(render(CIRCLE, 480));
    assertThat((img.getRGB(2, 2) >>> 24) & 0xff).isLessThan(120);
  }
}
