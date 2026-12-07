package com.craftedbyk.api.shop;

/**
 * Which site a product or order belongs to (PLAN.md sec 3.2). Only craftedbyk.com sells in M1;
 * adding layerframe or lineart later is a data change, not a schema change.
 */
public enum Storefront {
  CRAFTEDBYK;

  /** Derives the storefront from an origin that has already passed the CORS check. */
  public static Storefront fromOrigin(String origin) {
    return CRAFTEDBYK;
  }
}
