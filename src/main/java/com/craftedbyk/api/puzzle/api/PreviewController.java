package com.craftedbyk.api.puzzle.api;

import com.craftedbyk.api.ops.OpsProperties;
import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preview.PreviewRenderer;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Customer previews. The browser gets only a watermarked PNG and the sizes, never the piece
 * geometry or the parameters. The ref ID fixes the puzzle, so the PNG can be cached for a year.
 */
@RestController
@RequestMapping("/api/puzzle")
public class PreviewController {

  private final PuzzleService puzzles;
  private final RefIds refIds;
  private final OpsProperties ops;

  public PreviewController(PuzzleService puzzles, RefIds refIds, OpsProperties ops) {
    this.puzzles = puzzles;
    this.refIds = refIds;
    this.ops = ops;
  }

  /** What the {@code /ref} page shows next to the picture. */
  public record RefInfo(int pieceCount, double widthMm, double heightMm, PanelShape panelShape) {}

  @GetMapping("/preview/{refId}.png")
  public ResponseEntity<byte[]> preview(
      @PathVariable String refId, @RequestParam(name = "w", defaultValue = "1200") int width) {
    if (!PreviewRenderer.WIDTHS.contains(width)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "width_not_allowed");
    }
    GeneratedPuzzle puzzle = puzzles.generate(spec(refId));
    byte[] png = PreviewRenderer.render(puzzle, width, ops.refBaseUrl() + refId);
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .body(png);
  }

  @GetMapping("/ref/{refId}")
  public ResponseEntity<RefInfo> ref(@PathVariable String refId) {
    PuzzleSpec spec = spec(refId);
    GeneratedPuzzle puzzle = puzzles.generate(spec);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .body(
            new RefInfo(
                puzzle.jigsaw().npieces(), spec.widthMm(), spec.heightMm(), spec.panelShape));
  }

  private PuzzleSpec spec(String refId) {
    return refIds
        .decode(refId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_ref"));
  }
}
