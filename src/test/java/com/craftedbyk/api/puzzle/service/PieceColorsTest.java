package com.craftedbyk.api.puzzle.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The palette is only in the API: the /ops preview colors are the colored export's colors. */
class PieceColorsTest {

  private static final Pattern FILL = Pattern.compile("<path fill=\"(#[0-9A-Fa-f]{6})\"");

  @Test
  void squarePanelColorsAreTheColoredExportInPieceOrder() {
    GeneratedPuzzle puzzle =
        new PuzzleService()
            .generate(new PuzzleSpec(42, false, 13, 13, 6, 7, 4, 4, 12, TileShape.CIRCULAR));
    List<String> fills = FILL.matcher(puzzle.coloredSvg()).results().map(m -> m.group(1)).toList();
    assertThat(puzzle.pieceColors()).hasSize(puzzle.piecePaths().size()).isEqualTo(fills);
  }

  @Test
  void roundPanelColorsCoverAllPiecesAndKeepTheExportColors() {
    GeneratedPuzzle puzzle =
        new PuzzleService()
            .generate(
                new PuzzleSpec(
                    42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR, PanelShape.CIRCLE, 110));
    List<String> colors = puzzle.pieceColors();
    assertThat(colors).hasSize(puzzle.piecePaths().size());
    // The export leaves out pieces outside the disc, but every color it uses is in the list.
    FILL.matcher(puzzle.coloredSvg())
        .results()
        .forEach(m -> assertThat(colors).contains(m.group(1)));
  }
}
