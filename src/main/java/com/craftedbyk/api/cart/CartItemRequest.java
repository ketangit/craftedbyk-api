package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * {@code PUT /api/cart/items}: a catalog product ({@code productId}) or a custom puzzle ({@code
 * customPuzzle}: a preset with the seed shown after generation, and {@code material}). For a custom
 * puzzle, {@code quantity} is the quantity to set. For a catalog product, it is the number of units
 * to add: each unit is a new line with its own random seed. Prices and raw generator parameters are
 * never accepted from the client.
 */
public record CartItemRequest(
    Long productId,
    CustomPuzzleRequest customPuzzle,
    String material,
    @Min(1) @Max(50) int quantity) {}
