package com.craftedbyk.api.puzzle.preset;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * The puzzles that customers can order (PLAN.md section 8.19). Each preset fixes the panel: the
 * grid, the border, the corners and, for the coaster, the diameter. All tiles are circular. The
 * squares and rectangles have 12 mm tiles; the coaster has 8 mm tiles. The sizes come from the 300
 * x 500 mm plywood sheet: each size is a simple part of a sheet, with the bottom part and the top
 * part of each puzzle on the sheet.
 *
 * <p>The tile ranges (minimum and maximum tiles in one piece) were measured with 200 seeds for each
 * size. The comments give the median piece count.
 */
public enum PuzzlePreset {
  /** 142 x 142 mm, 3 puzzles a sheet. About 7 / 13 / 23 pieces. */
  SQUARE_SMALL(Shape.SQUARE, Size.SMALL, 10, 10, 11, 1800, 1, r(6, 14), r(4, 8), r(2, 6)),
  /** 168 x 168 mm, 1 puzzle a sheet, with room for coasters. About 10 / 22 / 40 pieces. */
  SQUARE_MEDIUM(Shape.SQUARE, Size.MEDIUM, 13, 13, 6, 2500, 1, r(7, 17), r(4, 8), r(2, 6)),
  /** 242 x 242 mm, 1 puzzle a sheet. About 18 / 36 / 63 pieces. */
  SQUARE_LARGE(Shape.SQUARE, Size.LARGE, 19, 19, 7, 3200, 1, r(9, 21), r(5, 11), r(3, 7)),
  /** 142 x 238 mm, 2 puzzles a sheet. About 11 / 24 / 43 pieces. */
  RECTANGLE_MEDIUM(Shape.RECTANGLE, Size.MEDIUM, 10, 18, 11, 2700, 1, r(7, 17), r(4, 8), r(2, 6)),
  /** 290 x 242 mm, 1 puzzle a sheet. About 22 / 43 / 77 pieces. */
  RECTANGLE_LARGE(Shape.RECTANGLE, Size.LARGE, 23, 19, 7, 3800, 1, r(9, 21), r(5, 11), r(3, 7)),
  /**
   * 120 mm round coaster, sold as a set of 2 with the same pattern. Expert only, about 20 pieces. 8
   * mm tiles: the 14 x 14 grid (112 mm) covers the 110 mm disc inside the 5 mm ring. Edge parts
   * smaller than one tile join the ring (see {@code CircleFractalJigsaw.sliverAreaMm2}).
   */
  COASTER(Shape.COASTER, null, 14, 14, 5, 1800, 2, null, null, r(4, 12));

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

  /** Tile radius of the squares and rectangles (12 mm tiles). */
  public static final double TILE_RADIUS_MM = 6.0;

  /** Tile radius of the coaster (8 mm tiles). */
  public static final double COASTER_TILE_RADIUS_MM = 4.0;

  public static final double CORNER_MM = 4.0;
  public static final double COASTER_DIAMETER_MM = 120.0;

  private final Shape shape;
  private final Size size;
  private final int ncols;
  private final int nrows;
  private final double frame;
  private final long basePriceCents;
  private final int unitsPerItem;
  private final Map<Difficulty, int[]> tileRanges = new EnumMap<>(Difficulty.class);

  PuzzlePreset(
      Shape shape,
      Size size,
      int ncols,
      int nrows,
      double frame,
      long basePriceCents,
      int unitsPerItem,
      int[] easy,
      int[] hard,
      int[] expert) {
    this.shape = shape;
    this.size = size;
    this.ncols = ncols;
    this.nrows = nrows;
    this.frame = frame;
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

  /** The tile radius in mm (half the tile width). */
  public double tileRadius() {
    return shape == Shape.COASTER ? COASTER_TILE_RADIUS_MM : TILE_RADIUS_MM;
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
        tileRadius(),
        frame,
        coaster ? 0 : CORNER_MM,
        range[0],
        range[1],
        TileShape.CIRCULAR,
        panelShape(),
        coaster ? COASTER_DIAMETER_MM : PuzzleSpec.DEFAULT_PANEL_DIAMETER);
  }
}
