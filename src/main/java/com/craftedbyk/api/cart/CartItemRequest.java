package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.api.PuzzleRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * {@code PUT /api/cart/items}: a catalog product ({@code productId}) or a custom puzzle ({@code
 * customSpec} + {@code material}), with the quantity to set. Prices are never accepted from the
 * client.
 */
public record CartItemRequest(
    Long productId,
    @Valid PuzzleRequest customSpec,
    String material,
    @Min(1) @Max(50) int quantity) {}
