package com.craftedbyk.api.puzzle.service;

import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.shop.Material;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Fixed prices for custom puzzles (cents, USD), PLAN.md section 8.19. The price depends only on the
 * preset, the difficulty and the material, so it does not change when the customer shuffles the
 * pattern:
 *
 * <ul>
 *   <li>the base price of the preset is for colored pieces at the easiest level;
 *   <li>Hard adds 3 USD and Expert adds 7 USD (a preset with one level has no step);
 *   <li>natural (unpainted) pieces cost 7 USD less.
 * </ul>
 */
@Service
public class PricingService {

  static final long NATURAL_DISCOUNT_CENTS = 700;

  public long priceCents(PuzzlePreset preset, Difficulty difficulty, Material material) {
    if (!preset.allows(difficulty)) {
      throw new IllegalArgumentException("difficulty_not_available");
    }
    long step = preset.allows(Difficulty.EASY) ? difficulty.priceStepCents() : 0;
    long discount = material == Material.BIRCH_PLY ? NATURAL_DISCOUNT_CENTS : 0;
    return preset.basePriceCents() + step - discount;
  }

  public Map<Material, Long> quoteAll(PuzzlePreset preset, Difficulty difficulty) {
    Map<Material, Long> quotes = new EnumMap<>(Material.class);
    for (Material m : Material.values()) {
      quotes.put(m, priceCents(preset, difficulty, m));
    }
    return quotes;
  }
}
