package com.craftedbyk.api.puzzle.ref;

import static org.assertj.core.api.Assertions.assertThat;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The ref ID catalog. QR codes on sold puzzles keep a revision and an entry number, so an entry of
 * a revision must never change. If a test here fails after a change to the presets, the palette or
 * the color rule, add a new revision in {@link RefCatalog}; do not change the expected values.
 */
class RefCatalogTest {

  @Test
  void everyPresetHasAnEntryInTheCurrentRevision() {
    for (PuzzlePreset p : PuzzlePreset.values()) {
      for (Difficulty d : Difficulty.values()) {
        if (!p.allows(d)) continue;
        assertThat(RefCatalog.find(p.spec(d, 1, false))).as("%s %s", p, d).isPresent();
      }
    }
  }

  @Test
  void materialNumbersNeverChange() {
    assertThat(RefCatalog.MATERIALS)
        .containsExactly(Material.BIRCH_PLY, Material.BIRCH_PLY_COLORED);
    assertThat(RefCatalog.MATERIALS).containsAll(List.of(Material.values()));
  }

  /** Revision 1 is frozen: every entry, field by field. */
  @Test
  void revision1IsFrozen() {
    String table =
        RefCatalog.revision(1).stream()
            .map(e ->
                String.join(
                    " ",
                    e.name(),
                    e.ncols() + "x" + e.nrows(),
                    "r" + e.tileRadius(),
                    "f" + e.frame(),
                    "c" + e.frameCorner(),
                    e.panelShape().name(),
                    "d" + e.panelDiameter(),
                    e.minPieceSize() + "-" + e.maxPieceSize()))
            .collect(Collectors.joining("\n"));
    assertThat(table)
        .isEqualTo(
            """
            SQUARE_SMALL EASY 16x16 r4.125 f5.0 c4.0 SQUARE d110.0 15-34
            SQUARE_SMALL HARD 16x16 r4.125 f5.0 c4.0 SQUARE d110.0 9-20
            SQUARE_SMALL EXPERT 16x16 r4.125 f5.0 c4.0 SQUARE d110.0 5-12
            SQUARE_MEDIUM EASY 20x20 r3.95 f5.0 c4.0 SQUARE d110.0 17-39
            SQUARE_MEDIUM HARD 20x20 r3.95 f5.0 c4.0 SQUARE d110.0 9-20
            SQUARE_MEDIUM EXPERT 20x20 r3.95 f5.0 c4.0 SQUARE d110.0 5-11
            SQUARE_LARGE EASY 23x23 r5.0 f5.0 c4.0 SQUARE d110.0 13-30
            SQUARE_LARGE HARD 23x23 r5.0 f5.0 c4.0 SQUARE d110.0 7-16
            SQUARE_LARGE EXPERT 23x23 r5.0 f5.0 c4.0 SQUARE d110.0 4-10
            RECTANGLE_MEDIUM EASY 13x23 r5.0 f5.0 c4.0 SQUARE d110.0 12-28
            RECTANGLE_MEDIUM HARD 13x23 r5.0 f5.0 c4.0 SQUARE d110.0 6-13
            RECTANGLE_MEDIUM EXPERT 13x23 r5.0 f5.0 c4.0 SQUARE d110.0 4-7
            RECTANGLE_LARGE EASY 28x23 r5.0 f5.0 c4.0 SQUARE d110.0 13-30
            RECTANGLE_LARGE HARD 28x23 r5.0 f5.0 c4.0 SQUARE d110.0 7-17
            RECTANGLE_LARGE EXPERT 28x23 r5.0 f5.0 c4.0 SQUARE d110.0 4-10
            COASTER EXPERT 14x14 r4.0 f5.0 c0.0 CIRCLE d120.0 4-12\
            """);
  }

  /**
   * Revision 1 also fixes the cut lines and the colors (palette and color rule). The value is a
   * SHA-256 prefix of the laser SVG, the colored SVG and the piece colors of every entry at seed
   * 4242.
   */
  @Test
  void revision1ShapesAndColorsAreFrozen() throws Exception {
    MessageDigest sha = MessageDigest.getInstance("SHA-256");
    PuzzleService service = new PuzzleService();
    for (RefCatalog.Entry e : RefCatalog.revision(1)) {
      PuzzleSpec spec = e.spec(4242);
      GeneratedPuzzle g = service.generate(spec);
      sha.update(g.laserSvg().getBytes(StandardCharsets.UTF_8));
      sha.update(g.coloredSvg().getBytes(StandardCharsets.UTF_8));
      sha.update(String.join(",", g.pieceColors()).getBytes(StandardCharsets.UTF_8));
    }
    String digest = HexFormat.of().formatHex(sha.digest()).substring(0, 32);
    assertThat(digest).isEqualTo("0b23fe0a9169aeb39461d8fb3c2902ce");
  }
}
