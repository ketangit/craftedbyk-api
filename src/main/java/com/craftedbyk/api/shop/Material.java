package com.craftedbyk.api.shop;

/**
 * The materials. Both are 3 mm birch plywood. With {@code BIRCH_PLY_COLORED} the pieces are painted
 * in the palette colors (docs/COLORS.md); with {@code BIRCH_PLY} they are not painted. The price
 * rule is in {@code PricingService}.
 */
public enum Material {
  BIRCH_PLY("3 mm birch plywood, natural pieces"),
  BIRCH_PLY_COLORED("3 mm birch plywood, colored pieces");

  private final String label;

  Material(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }
}
