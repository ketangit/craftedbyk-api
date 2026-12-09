package com.craftedbyk.api.puzzle.service;

import com.craftedbyk.api.puzzle.generator.CircleFractalJigsaw;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import java.util.List;

/** A generated puzzle plus everything needed to preview it or make the operator's laser file. */
public record GeneratedPuzzle(
    PuzzleSpec spec, CircleFractalJigsaw jigsaw, double seedUsed, double coloringSeed) {

  public List<String> piecePaths() {
    return jigsaw.multipaths(spec.frame, spec.tileRadius, spec.shape);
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
