package com.craftedbyk.api.puzzle.api;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Raw generator parameters; dimensions in millimetres. Only the laser-operator endpoints ({@code
 * /api/ops/*}) accept this body. The public endpoints accept only a preset ({@code
 * CustomPuzzleRequest}). An order item keeps its resolved spec in this form, so a later change to
 * the preset table does not change a puzzle that was already ordered.
 *
 * <p>Dimensions in millimetres. Double-typed fields are range-checked by the PuzzleSpec constructor
 * (Bean Validation does not support @DecimalMin on primitive doubles).
 *
 * <p>{@code panelShape} selects the overall outline: {@code SQUARE} (default, rounded-rectangle
 * tray) or {@code CIRCLE} (round coaster). When omitted in the request body it defaults to {@code
 * SQUARE}, so existing clients are unaffected. {@code panelDiameter} (millimetres) applies only to
 * circular panels; when omitted it defaults to 110&nbsp;mm.
 *
 * <p>Tile size can be given either as {@code tileRadius} (millimetres, legacy) or as {@code
 * pieceWidth} — the width in millimetres of one puzzle tile/bump, i.e. {@code 2 × tileRadius}. When
 * both are present {@code pieceWidth} wins; when {@code pieceWidth} is omitted the behaviour is
 * unchanged.
 */
public record PuzzleRequest(
    double seed,
    boolean nonDeterministic,
    @Min(2) @Max(250) int ncols,
    @Min(2) @Max(250) int nrows,
    Double tileRadius,
    Double pieceWidth,
    double frame,
    double frameCorner,
    @Min(2) @Max(62500) int minPieceSize,
    @Min(2) @Max(62500) int maxPieceSize,
    @NotNull TileShape shape,
    PanelShape panelShape,
    Double panelDiameter) {

  /** The request that gives exactly this spec. */
  public static PuzzleRequest of(PuzzleSpec s) {
    return new PuzzleRequest(
        s.seed,
        s.nonDeterministic,
        s.ncols,
        s.nrows,
        s.tileRadius,
        null,
        s.frame,
        s.frameCorner,
        s.minPieceSize,
        s.maxPieceSize,
        s.shape,
        s.panelShape,
        s.panelDiameter);
  }

  public PuzzleSpec toSpec() {
    PanelShape panel = panelShape == null ? PanelShape.SQUARE : panelShape;
    double diameter =
        panelDiameter == null || panelDiameter <= 0
            ? PuzzleSpec.DEFAULT_PANEL_DIAMETER
            : panelDiameter;
    double rad =
        pieceWidth != null && pieceWidth > 0
            ? pieceWidth / 2.0
            : tileRadius == null ? 0 : tileRadius;
    return new PuzzleSpec(
        seed,
        nonDeterministic,
        ncols,
        nrows,
        rad,
        frame,
        frameCorner,
        minPieceSize,
        maxPieceSize,
        shape,
        panel,
        diameter);
  }
}
