package com.craftedbyk.api.shop;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A catalog product: a preset at a fixed difficulty, with a fixed material and price. The showcase
 * seed gives the picture on /shop and /product. Each unit that a customer orders gets its own
 * random seed (PLAN.md section 8.8). The raw generator columns must agree with the preset
 * (ShopApiTest).
 */
@Entity
@Table(name = "products")
public class Product {

  @Id private Long id;

  @Enumerated(EnumType.STRING)
  private Storefront storefront;

  private String slug;
  private String name;
  private String description;

  @Enumerated(EnumType.STRING)
  private Material material;

  private long priceCents;

  // generator spec
  private double seed;
  private int ncols;
  private int nrows;
  private double tileRadius;
  private double frame;
  private double frameCorner;
  private int minPieceSize;
  private int maxPieceSize;
  private String shape;

  // the preset that the customer gets (PLAN.md section 8.19); the coaster has no size
  @Enumerated(EnumType.STRING)
  private PuzzlePreset.Shape presetShape;

  @Enumerated(EnumType.STRING)
  private PuzzlePreset.Size presetSize;

  @Enumerated(EnumType.STRING)
  private Difficulty difficulty;

  protected Product() {}

  public Long getId() {
    return id;
  }

  @com.fasterxml.jackson.annotation.JsonIgnore
  public Storefront getStorefront() {
    return storefront;
  }

  public String getSlug() {
    return slug;
  }

  public String getName() {
    return name;
  }

  public String getDescription() {
    return description;
  }

  public Material getMaterial() {
    return material;
  }

  public long getPriceCents() {
    return priceCents;
  }

  public double getSeed() {
    return seed;
  }

  public int getNcols() {
    return ncols;
  }

  public int getNrows() {
    return nrows;
  }

  public double getTileRadius() {
    return tileRadius;
  }

  public double getFrame() {
    return frame;
  }

  public double getFrameCorner() {
    return frameCorner;
  }

  public int getMinPieceSize() {
    return minPieceSize;
  }

  public int getMaxPieceSize() {
    return maxPieceSize;
  }

  public String getShape() {
    return shape;
  }

  /** The preset of this product. */
  public PuzzlePreset preset() {
    return PuzzlePreset.find(presetShape, presetSize)
        .orElseThrow(() -> new IllegalStateException("product " + id + " has no preset"));
  }

  public Difficulty getDifficulty() {
    return difficulty;
  }

  /**
   * The preset choice with a seed. The cart gives each unit a new random seed (PLAN.md section
   * 8.8).
   */
  public CustomPuzzleRequest.Choice choice(double seed) {
    return new CustomPuzzleRequest.Choice(preset(), difficulty, seed, false);
  }

  /** The generator input of the showcase puzzle (the picture on /shop and /product). */
  public PuzzleSpec toSpec() {
    return choice(seed).spec();
  }
}
