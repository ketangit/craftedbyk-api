package com.craftedbyk.api.puzzle.api;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/puzzle")
public class PuzzleController {

  private final PuzzleService puzzleService;
  private final PricingService pricingService;
  private final RefIds refIds;

  public PuzzleController(
      PuzzleService puzzleService, PricingService pricingService, RefIds refIds) {
    this.puzzleService = puzzleService;
    this.pricingService = pricingService;
    this.refIds = refIds;
  }

  /**
   * Generates a preset puzzle. The body is a {@link CustomPuzzleRequest}; raw generator parameters
   * are not accepted here.
   */
  @PostMapping("/generate")
  public PuzzleResponse generate(@RequestBody CustomPuzzleRequest request) {
    CustomPuzzleRequest.Choice choice = request.resolve();
    PuzzleSpec spec = choice.spec();
    GeneratedPuzzle puzzle = puzzleService.generate(spec);
    Map<String, Long> quotes = new LinkedHashMap<>();
    pricingService
        .quoteAll(choice.preset(), choice.difficulty())
        .forEach((Material m, Long cents) -> quotes.put(m.name(), cents));
    CustomPuzzleRequest shown = choice.canonical(puzzle.seedUsed());
    return new PuzzleResponse(
        shown.shape(),
        shown.size(),
        shown.difficulty(),
        puzzle.seedUsed(),
        spec.widthMm(),
        spec.heightMm(),
        puzzle.pieceCount(),
        choice.preset().unitsPerItem(),
        refIds
            .encode(puzzle.resolvedSpec(), Material.BIRCH_PLY_COLORED)
            .orElseThrow(() -> new IllegalStateException("preset missing from the ref catalog")),
        quotes);
  }
}
