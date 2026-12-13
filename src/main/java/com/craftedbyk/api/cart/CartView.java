package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import java.util.List;

/** The cart as returned to the client. Prices are computed on read; the cart stores none. */
public record CartView(List<Line> items, int itemCount, long subtotalCents) {

  public static final CartView EMPTY = new CartView(List.of(), 0, 0);

  /**
   * One cart line. {@code key} addresses it in {@code PATCH}/{@code DELETE /api/cart/items/{key}}.
   * Each line has its preset choice ({@code customPuzzle}, with the seed), never the generator
   * parameters. A {@code product} line is one unit of a catalog product with its own random seed.
   * {@code unitsPerItem} is 2 for the coaster set. {@code refId} gives the preview PNG.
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
      int unitsPerItem,
      String refId) {}
}
