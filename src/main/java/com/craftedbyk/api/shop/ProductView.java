package com.craftedbyk.api.shop;

/**
 * A catalog product as the website gets it: the name, the material, the price and what the shop
 * shows (size, piece count and the ref ID of the watermarked preview PNG). It has no generator
 * parameters.
 */
public record ProductView(
    long id,
    String slug,
    String name,
    String description,
    Material material,
    long priceCents,
    double widthMm,
    double heightMm,
    int pieceCount,
    int unitsPerItem,
    String refId) {}
