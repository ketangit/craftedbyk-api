package com.craftedbyk.api.puzzle.api;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import jakarta.validation.Valid;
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

  @PostMapping("/generate")
  public PuzzleResponse generate(@Valid @RequestBody PuzzleRequest request) {
    PuzzleSpec spec = request.toSpec();
    GeneratedPuzzle puzzle = puzzleService.generate(spec);
    Map<String, Long> quotes = new LinkedHashMap<>();
    pricingService
        .quoteAll(spec, puzzle.jigsaw().npieces())
        .forEach((Material m, Long cents) -> quotes.put(m.name(), cents));
    return new PuzzleResponse(
        puzzle.seedUsed(),
        spec.widthMm(),
        spec.heightMm(),
        puzzle.jigsaw().npieces(),
        refIds.encode(puzzle.resolvedSpec()),
        quotes);
  }
}
