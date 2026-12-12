package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import java.util.List;

/** The cart as returned to the client. Prices are computed on read; the cart stores none. */
public record CartView(List<Line> items, int itemCount, long subtotalCents) {

  public static final CartView EMPTY = new CartView(List.of(), 0, 0);

  /**
   * One cart line. {@code key} addresses it in {@code PATCH}/{@code DELETE /api/cart/items/{key}}.
   * A custom line has its preset choice ({@code customPuzzle}), never the generator parameters.
   * {@code unitsPerItem} is 2 for the coaster set.
   */
  public record Line(
      String key,
      String kind,
      Long productId,
      String name,
      String material,
      int quantity,
      long unitPriceCents,
      CustomPuzzleRequest customPuzzle,
      Integer pieceCount,
      int unitsPerItem) {}
}
