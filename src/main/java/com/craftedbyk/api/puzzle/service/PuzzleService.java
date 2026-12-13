package com.craftedbyk.api.puzzle.service;

import com.craftedbyk.api.puzzle.generator.CircleFractalJigsaw;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.SinRandom;
import java.security.SecureRandom;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PuzzleService {

  private final SecureRandom entropy = new SecureRandom();

  /**
   * Generates a puzzle. When {@code spec.nonDeterministic} is set, a fresh seed is drawn from OS
   * entropy ({@link SecureRandom}) so every click yields a unique puzzle; the drawn seed is
   * reported back so the exact same puzzle can still be exported and re-ordered.
   */
  public GeneratedPuzzle generate(PuzzleSpec spec) {
    double seedUsed = spec.nonDeterministic ? (double) entropy.nextInt(100_000_000) : spec.seed;
    SinRandom rng = new SinRandom(seedUsed);
    CircleFractalJigsaw jigsaw =
        new CircleFractalJigsaw(spec.ncols, spec.nrows, spec.minPieceSize, spec.maxPieceSize, rng);
    jigsaw.generateAll();
    if (jigsaw.npieces() == 0) {
      // a minimum piece size near the tile count can leave no piece at all
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "no_pieces");
    }
    return new GeneratedPuzzle(spec, jigsaw, seedUsed, rng.currentSeed());
  }
}
