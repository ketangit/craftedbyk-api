package com.craftedbyk.api.puzzle.ref;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.shop.Material;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The frozen tables of the ref ID (PLAN.md section 8.16). A ref ID keeps only a catalog revision,
 * an entry number, a material number and the seed. These tables turn the numbers back into the
 * generator input, so an engraved QR code always gives the same puzzle.
 *
 * <p>A revision covers the preset table, the palette and the color rule. <b>Never change a
 * revision.</b> When {@code PuzzlePreset}, the palette ({@code CircleFractalJigsaw.
 * ACRYLIC_PIECE_COLORS}) or the color rule changes, add the next revision with the new values and
 * make it {@link #CURRENT}. Keep the earlier revisions as they are: their QR codes are on sold
 * puzzles. A revision that has another palette or color rule must also keep the earlier one in the
 * generator. {@code RefCatalogTest} fails when a preset has no entry in the current revision, and
 * when an entry of a revision changes.
 *
 * <p>Material numbers are the same in all revisions. A new material gets the next number; a number
 * is never used for another material.
 */
public final class RefCatalog {

  /** The revision that new IDs use. */
  public static final int CURRENT = 1;

  /** Material number to material. At most 256. */
  static final List<Material> MATERIALS = List.of(Material.BIRCH_PLY, Material.BIRCH_PLY_COLORED);

  /**
   * One generator input without the seed: a preset at one difficulty.
   *
   * @param name the preset and difficulty, for people (not used to decode)
   */
  public record Entry(
      String name,
      int ncols,
      int nrows,
      double tileRadius,
      double frame,
      double frameCorner,
      PanelShape panelShape,
      double panelDiameter,
      int minPieceSize,
      int maxPieceSize) {

    PuzzleSpec spec(long seed) {
      return new PuzzleSpec(
          seed,
          false,
          ncols,
          nrows,
          tileRadius,
          frame,
          frameCorner,
          minPieceSize,
          maxPieceSize,
          TileShape.CIRCULAR,
          panelShape,
          panelDiameter);
    }

    boolean matches(PuzzleSpec s) {
      return s.ncols == ncols
          && s.nrows == nrows
          && s.tileRadius == tileRadius
          && s.frame == frame
          && s.frameCorner == frameCorner
          && s.panelShape == panelShape
          && s.panelDiameter == panelDiameter
          && s.minPieceSize == minPieceSize
          && s.maxPieceSize == maxPieceSize
          && s.shape == TileShape.CIRCULAR;
    }
  }

  private static Entry square(String name, int n, double r, int min, int max) {
    return rect(name, n, n, r, min, max);
  }

  private static Entry rect(String name, int ncols, int nrows, double r, int min, int max) {
    return new Entry(name, ncols, nrows, r, 5, 4, PanelShape.SQUARE, 110, min, max);
  }

  /** Revision 1 (2026-12-13): the presets with the 5 mm border. Entry number = list index. */
  private static final List<Entry> REVISION_1 =
      List.of(
          square("SQUARE_SMALL EASY", 16, 4.125, 15, 34),
          square("SQUARE_SMALL HARD", 16, 4.125, 9, 20),
          square("SQUARE_SMALL EXPERT", 16, 4.125, 5, 12),
          square("SQUARE_MEDIUM EASY", 20, 3.95, 17, 39),
          square("SQUARE_MEDIUM HARD", 20, 3.95, 9, 20),
          square("SQUARE_MEDIUM EXPERT", 20, 3.95, 5, 11),
          square("SQUARE_LARGE EASY", 23, 5, 13, 30),
          square("SQUARE_LARGE HARD", 23, 5, 7, 16),
          square("SQUARE_LARGE EXPERT", 23, 5, 4, 10),
          rect("RECTANGLE_MEDIUM EASY", 13, 23, 5, 12, 28),
          rect("RECTANGLE_MEDIUM HARD", 13, 23, 5, 6, 13),
          rect("RECTANGLE_MEDIUM EXPERT", 13, 23, 5, 4, 7),
          rect("RECTANGLE_LARGE EASY", 28, 23, 5, 13, 30),
          rect("RECTANGLE_LARGE HARD", 28, 23, 5, 7, 17),
          rect("RECTANGLE_LARGE EXPERT", 28, 23, 5, 4, 10),
          new Entry("COASTER EXPERT", 14, 14, 4, 5, 0, PanelShape.CIRCLE, 120, 4, 12));

  private static final Map<Integer, List<Entry>> REVISIONS = Map.of(1, REVISION_1);

  private RefCatalog() {}

  /** The entries of a revision. Empty for an unknown revision. */
  public static List<Entry> revision(int revision) {
    return REVISIONS.getOrDefault(revision, List.of());
  }

  /** The entry number of a spec in the current revision. Empty if the spec is not a preset. */
  static Optional<Integer> find(PuzzleSpec spec) {
    List<Entry> entries = revision(CURRENT);
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i).matches(spec)) return Optional.of(i);
    }
    return Optional.empty();
  }
}
