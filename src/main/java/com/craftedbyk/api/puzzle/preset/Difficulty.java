package com.craftedbyk.api.puzzle.preset;

/**
 * How hard a preset puzzle is. A harder level has smaller pieces (fewer tiles in each piece), so
 * the same panel has more pieces. The tile ranges for each size are in {@link PuzzlePreset}.
 */
public enum Difficulty {
  EASY(0),
  HARD(300),
  EXPERT(700);

  private final long priceStepCents;

  Difficulty(long priceStepCents) {
    this.priceStepCents = priceStepCents;
  }

  /** The price added to the base (Easy) price of a preset. */
  public long priceStepCents() {
    return priceStepCents;
  }
}
