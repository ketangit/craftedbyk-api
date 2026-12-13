package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * {@code PUT /api/cart/items}: a catalog product ({@code productId}) or a custom puzzle ({@code
 * customPuzzle}: a preset with the seed shown after generation, and {@code material}), with the
 * quantity to set. Prices and raw generator parameters are never accepted from the client.
 */
public record CartItemRequest(
    Long productId,
    CustomPuzzleRequest customPuzzle,
    String material,
    @Min(1) @Max(50) int quantity) {}
