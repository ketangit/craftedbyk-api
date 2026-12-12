package com.craftedbyk.api.puzzle.service;

import com.craftedbyk.api.puzzle.generator.CircleFractalJigsaw;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import java.util.List;

/** A generated puzzle plus everything needed to preview it or make the operator's laser file. */
public record GeneratedPuzzle(
    PuzzleSpec spec, CircleFractalJigsaw jigsaw, double seedUsed, double coloringSeed) {

  /** The spec with the seed that was used: always deterministic, so it has a ref ID. */
  public PuzzleSpec resolvedSpec() {
    return new PuzzleSpec(
        seedUsed,
        false,
        spec.ncols,
        spec.nrows,
        spec.tileRadius,
        spec.frame,
        spec.frameCorner,
        spec.minPieceSize,
        spec.maxPieceSize,
        spec.shape,
        spec.panelShape,
        spec.panelDiameter);
  }

  /**
   * The number of pieces that the laser cuts. For a round panel it counts the pieces after the trim
   * to the disc, so use it (not {@code jigsaw().npieces()}) for every count that a person sees.
   */
  public int pieceCount() {
    return jigsaw.pieceCount(
        spec.frame, spec.tileRadius, spec.shape, spec.panelShape, spec.panelDiameter);
  }

  public List<String> piecePaths() {
    return jigsaw.multipaths(spec.frame, spec.tileRadius, spec.shape);
  }

  /** The colour of each piece, in the order of {@link #piecePaths}. */
  public List<String> pieceColors() {
    return jigsaw.pieceColors(spec.frame, spec.tileRadius);
  }

  public String framePath() {
    return jigsaw.createFrame(
        spec.frame, spec.tileRadius, spec.frameCorner, spec.panelShape, spec.panelDiameter);
  }

  /** Laser cut lines: every edge once, black, width 0.1 (non-overlapping). */
  public String laserSvg() {
    return jigsaw.exportSvgNoOverlap(
        spec.frame,
        spec.tileRadius,
        spec.shape,
        spec.frameCorner,
        spec.panelShape,
        spec.panelDiameter);
  }

  /** Filled pieces in the preview colors (one {@code fill="#rrggbb"} for each piece). */
  public String coloredSvg() {
    return jigsaw.exportSvgColored(
        spec.frame,
        spec.tileRadius,
        spec.shape,
        spec.frameCorner,
        coloringSeed,
        spec.panelShape,
        spec.panelDiameter);
  }
}
