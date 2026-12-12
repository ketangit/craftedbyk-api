package com.craftedbyk.api.puzzle.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class PuzzleServiceTest {

  @Test
  void aSpecThatGivesNoPieceIsRefused() {
    // 49 tiles and at least 30 tiles in a piece: the generator drops every piece.
    PuzzleSpec spec = new PuzzleSpec(1, false, 7, 7, 6, 8, 4, 30, 49, TileShape.CIRCULAR);
    assertThatThrownBy(() -> new PuzzleService().generate(spec))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("no_pieces");
  }
}
