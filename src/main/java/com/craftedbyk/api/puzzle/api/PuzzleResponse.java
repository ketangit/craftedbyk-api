package com.craftedbyk.api.puzzle.api;

import java.util.Map;

/**
 * Generation result for the website: the chosen preset, the sizes, the piece count, the ref ID of
 * the preview image and the fixed price for each material. It has no piece geometry and no
 * generator parameters; the preview is {@code GET /api/puzzle/preview/{refId}.png}.
 *
 * <p>{@code unitsPerItem} is 2 for the coaster set (two coasters with the same pattern) and 1 for
 * the other presets. The price is for the whole item.
 */
public record PuzzleResponse(
    String shape,
    String size,
    String difficulty,
    double seedUsed,
    double widthMm,
    double heightMm,
    int pieceCount,
    int unitsPerItem,
    String refId,
    Map<String, Long> priceCentsByMaterial) {}
