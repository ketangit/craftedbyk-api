package com.craftedbyk.api.puzzle.api;

import java.util.Map;

/**
 * Generation result for the website: sizes, the ref ID of the preview image and the price quotes.
 * It has no piece geometry; the preview is {@code GET /api/puzzle/preview/{refId}.png}.
 */
public record PuzzleResponse(
    double seedUsed,
    double widthMm,
    double heightMm,
    int pieceCount,
    String refId,
    Map<String, Long> priceCentsByMaterial) {}
