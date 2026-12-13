package com.craftedbyk.api.puzzle.preset;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * The puzzles that customers can order (PLAN.md section 8.19). Each preset fixes the panel: the
 * grid, the tile size, the border, the corners and, for the coaster, the diameter. All tiles are
 * circular and all borders are 5 mm. Square Small (142 mm) and Square Medium (168 mm) keep their
 * earlier sizes: Square Small has 16 x 16 tiles of 8.25 mm and Square Medium has 20 x 20 tiles of
 * 7.9 mm, so that the tiles fill the space inside the border exactly. The other squares and
 * rectangles have 10 mm tiles and the coaster has 8 mm tiles; each of these sizes is the largest
 * grid that puts the same number of puzzles (bottom part and top part) on a 300 x 500 mm sheet.
 *
 * <p>The tile ranges (minimum and maximum tiles in one piece) were measured with 200 seeds for each
 * size, to keep the piece counts of the earlier presets. The comments give the median piece count.
 */
public enum PuzzlePreset {
  /** 142 x 142 mm (16 x 16 tiles of 8.25 mm), 3 puzzles a sheet. About 7 / 13 / 24 pieces. */
  SQUARE_SMALL(Shape.SQUARE, Size.SMALL, 16, 16, 4.125, 1800, 1, r(15, 34), r(9, 20), r(5, 12)),
  /**
   * 168 x 168 mm (20 x 20 tiles of 7.9 mm), 1 puzzle a sheet, with a 120 mm strip for coasters.
   * About 10 / 21 / 40 pieces.
   */
  SQUARE_MEDIUM(Shape.SQUARE, Size.MEDIUM, 20, 20, 3.95, 2500, 1, r(17, 39), r(9, 20), r(5, 11)),
  /** 240 x 240 mm (23 x 23 tiles of 10 mm), 1 puzzle a sheet. About 18 / 36 / 64 pieces. */
  SQUARE_LARGE(Shape.SQUARE, Size.LARGE, 23, 23, 5, 3200, 1, r(13, 30), r(7, 16), r(4, 10)),
  /** 140 x 240 mm (13 x 23 tiles of 10 mm), 2 puzzles a sheet. About 11 / 24 / 43 pieces. */
  RECTANGLE_MEDIUM(Shape.RECTANGLE, Size.MEDIUM, 13, 23, 5, 2700, 1, r(12, 28), r(6, 13), r(4, 7)),
  /** 290 x 240 mm (28 x 23 tiles of 10 mm), 1 puzzle a sheet. About 22 / 43 / 78 pieces. */
  RECTANGLE_LARGE(Shape.RECTANGLE, Size.LARGE, 28, 23, 5, 3800, 1, r(13, 30), r(7, 17), r(4, 10)),
  /**
   * 120 mm round coaster, sold as a set of 2 with the same pattern. Expert only, about 20 pieces. 8
   * mm tiles: the 14 x 14 grid (112 mm) covers the 110 mm disc inside the 5 mm ring. Edge parts
   * smaller than one tile join the ring (see {@code CircleFractalJigsaw.sliverAreaMm2}).
   */
  COASTER(Shape.COASTER, null, 14, 14, 4, 1800, 2, null, null, r(4, 12));

  /** The shape that the customer picks. */
  public enum Shape {
    SQUARE,
    RECTANGLE,
    COASTER
  }

  /** The size that the customer picks. The coaster has one size and no size value. */
  public enum Size {
    SMALL,
    MEDIUM,
    LARGE
  }

  /** The border of every square and rectangle, and the ring of the coaster. */
  public static final double FRAME_MM = 5.0;

  public static final double CORNER_MM = 4.0;
  public static final double COASTER_DIAMETER_MM = 120.0;

  private final Shape shape;
  private final Size size;
  private final int ncols;
  private final int nrows;
  private final double tileRadius;
  private final long basePriceCents;
  private final int unitsPerItem;
  private final Map<Difficulty, int[]> tileRanges = new EnumMap<>(Difficulty.class);

  PuzzlePreset(
      Shape shape,
      Size size,
      int ncols,
      int nrows,
      double tileRadius,
      long basePriceCents,
      int unitsPerItem,
      int[] easy,
      int[] hard,
      int[] expert) {
    this.shape = shape;
    this.size = size;
    this.ncols = ncols;
    this.nrows = nrows;
    this.tileRadius = tileRadius;
    this.basePriceCents = basePriceCents;
    this.unitsPerItem = unitsPerItem;
    if (easy != null) {
      tileRanges.put(Difficulty.EASY, easy);
    }
    if (hard != null) {
      tileRanges.put(Difficulty.HARD, hard);
    }
    tileRanges.put(Difficulty.EXPERT, expert);
  }

  private static int[] r(int min, int max) {
    return new int[] {min, max};
  }

  /** The preset for a shape and size, if it exists. The coaster has no size. */
  public static Optional<PuzzlePreset> find(Shape shape, Size size) {
    for (PuzzlePreset p : values()) {
      if (p.shape == shape && p.size == size) {
        return Optional.of(p);
      }
    }
    return Optional.empty();
  }

  public Shape shape() {
    return shape;
  }

  public Size size() {
    return size;
  }

  public PanelShape panelShape() {
    return shape == Shape.COASTER ? PanelShape.CIRCLE : PanelShape.SQUARE;
  }

  /** 2 for the coaster set (two coasters with the same pattern), else 1. */
  public int unitsPerItem() {
    return unitsPerItem;
  }

  /** The tile radius in mm (half the tile width; the arc radius of the cut lines). */
  public double tileRadius() {
    return tileRadius;
  }

  public boolean allows(Difficulty difficulty) {
    return tileRanges.containsKey(difficulty);
  }

  /** The base price: colored pieces, at the easiest level that the preset has. */
  public long basePriceCents() {
    return basePriceCents;
  }

  /** Minimum and maximum tiles in one piece. */
  public int[] tileRange(Difficulty difficulty) {
    int[] range = tileRanges.get(difficulty);
    if (range == null) {
      throw new IllegalArgumentException("difficulty_not_available");
    }
    return range.clone();
  }

  /** The generator input for this preset. */
  public PuzzleSpec spec(Difficulty difficulty, double seed, boolean nonDeterministic) {
    int[] range = tileRange(difficulty);
    boolean coaster = shape == Shape.COASTER;
    return new PuzzleSpec(
        seed,
        nonDeterministic,
        ncols,
        nrows,
        tileRadius,
        FRAME_MM,
        coaster ? 0 : CORNER_MM,
        range[0],
        range[1],
        TileShape.CIRCULAR,
        panelShape(),
        coaster ? COASTER_DIAMETER_MM : PuzzleSpec.DEFAULT_PANEL_DIAMETER);
  }
}
