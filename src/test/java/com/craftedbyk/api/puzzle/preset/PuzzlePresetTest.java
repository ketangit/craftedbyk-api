package com.craftedbyk.api.puzzle.preset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The preset table (PLAN.md section 8.19): sizes, sheet use, piece counts and prices. */
class PuzzlePresetTest {

  private final PuzzleService puzzles = new PuzzleService();
  private final PricingService pricing = new PricingService();

  @ParameterizedTest
  @CsvSource({
    "SQUARE_SMALL,     142, 142, 4.125",
    "SQUARE_MEDIUM,    168, 168, 4.9375",
    "SQUARE_LARGE,     240, 240, 5",
    "RECTANGLE_MEDIUM, 140, 240, 5",
    "RECTANGLE_LARGE,  290, 240, 5",
    "COASTER,          120, 120, 4"
  })
  void eachPresetHasItsExactSize(
      PuzzlePreset preset, double width, double height, double tileRadius) {
    for (Difficulty d : Difficulty.values()) {
      if (!preset.allows(d)) {
        continue;
      }
      PuzzleSpec spec = preset.spec(d, 1, false);
      assertThat(spec.widthMm()).isEqualTo(width);
      assertThat(spec.heightMm()).isEqualTo(height);
      assertThat(spec.tileRadius).isEqualTo(tileRadius);
      assertThat(spec.frame).isEqualTo(5.0);
    }
  }

  /**
   * Puzzles on one 300 x 500 mm sheet, 4 mm edge margin, 4 mm gap, 2 parts (bottom and top) for
   * each unit. Square Medium leaves room for coasters on the same sheet.
   */
  @ParameterizedTest
  @CsvSource({
    "SQUARE_SMALL,     3",
    "SQUARE_MEDIUM,    1",
    "SQUARE_LARGE,     1",
    "RECTANGLE_MEDIUM, 2",
    "RECTANGLE_LARGE,  1",
    "COASTER,          2"
  })
  void presetsFitTheSheet(PuzzlePreset preset, int itemsPerSheet) {
    PuzzleSpec spec = preset.spec(Difficulty.EXPERT, 1, false);
    int parts =
        Math.max(
            fit(292, spec.widthMm()) * fit(492, spec.heightMm()),
            fit(292, spec.heightMm()) * fit(492, spec.widthMm()));
    assertThat(parts / (2 * preset.unitsPerItem())).isEqualTo(itemsPerSheet);
  }

  private static int fit(double length, double part) {
    return (int) ((length + 4) / (part + 4));
  }

  /**
   * The median piece count of seeds 1 to 50 is in the range that 200 seeds gave when the presets
   * were chosen (10th to 90th percentile).
   */
  @ParameterizedTest
  @CsvSource({
    "SQUARE_SMALL,     EASY,    6,  8",
    "SQUARE_SMALL,     HARD,   11, 14",
    "SQUARE_SMALL,     EXPERT, 22, 26",
    "SQUARE_MEDIUM,    EASY,    9, 11",
    "SQUARE_MEDIUM,    HARD,   20, 23",
    "SQUARE_MEDIUM,    EXPERT, 39, 44",
    "SQUARE_LARGE,     EASY,   17, 20",
    "SQUARE_LARGE,     HARD,   33, 38",
    "SQUARE_LARGE,     EXPERT, 60, 67",
    "RECTANGLE_MEDIUM, EASY,    9, 12",
    "RECTANGLE_MEDIUM, HARD,   22, 26",
    "RECTANGLE_MEDIUM, EXPERT, 41, 46",
    "RECTANGLE_LARGE,  EASY,   21, 24",
    "RECTANGLE_LARGE,  HARD,   41, 45",
    "RECTANGLE_LARGE,  EXPERT, 75, 81",
    "COASTER,          EXPERT, 18, 23"
  })
  void pieceCountsStayInTheMeasuredRange(
      PuzzlePreset preset, Difficulty difficulty, int low, int high) {
    int[] counts = new int[50];
    for (int seed = 1; seed <= counts.length; seed++) {
      counts[seed - 1] = puzzles.generate(preset.spec(difficulty, seed, false)).pieceCount();
    }
    Arrays.sort(counts);
    assertThat(counts[counts.length / 2]).isBetween(low, high);
  }

  @ParameterizedTest
  @CsvSource({
    "SQUARE_SMALL,     EASY,   1800, 1100",
    "SQUARE_SMALL,     HARD,   2100, 1400",
    "SQUARE_SMALL,     EXPERT, 2500, 1800",
    "SQUARE_MEDIUM,    EASY,   2500, 1800",
    "SQUARE_MEDIUM,    HARD,   2800, 2100",
    "SQUARE_MEDIUM,    EXPERT, 3200, 2500",
    "SQUARE_LARGE,     EASY,   3200, 2500",
    "SQUARE_LARGE,     HARD,   3500, 2800",
    "SQUARE_LARGE,     EXPERT, 3900, 3200",
    "RECTANGLE_MEDIUM, EASY,   2700, 2000",
    "RECTANGLE_MEDIUM, HARD,   3000, 2300",
    "RECTANGLE_MEDIUM, EXPERT, 3400, 2700",
    "RECTANGLE_LARGE,  EASY,   3800, 3100",
    "RECTANGLE_LARGE,  HARD,   4100, 3400",
    "RECTANGLE_LARGE,  EXPERT, 4500, 3800",
    "COASTER,          EXPERT, 1800, 1100"
  })
  void priceTable(PuzzlePreset preset, Difficulty difficulty, long colored, long natural) {
    assertThat(pricing.priceCents(preset, difficulty, Material.BIRCH_PLY_COLORED))
        .isEqualTo(colored);
    assertThat(pricing.priceCents(preset, difficulty, Material.BIRCH_PLY)).isEqualTo(natural);
  }

  @Test
  void coasterIsARoundExpertOnlySetOfTwo() {
    PuzzlePreset coaster = PuzzlePreset.find(PuzzlePreset.Shape.COASTER, null).orElseThrow();
    assertThat(coaster).isEqualTo(PuzzlePreset.COASTER);
    assertThat(coaster.panelShape()).isEqualTo(PanelShape.CIRCLE);
    assertThat(coaster.unitsPerItem()).isEqualTo(2);
    assertThat(coaster.allows(Difficulty.EXPERT)).isTrue();
    assertThat(coaster.allows(Difficulty.EASY)).isFalse();
    assertThat(coaster.allows(Difficulty.HARD)).isFalse();
    assertThatThrownBy(() -> pricing.priceCents(coaster, Difficulty.EASY, Material.BIRCH_PLY))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void thereIsNoSmallRectangle() {
    assertThat(PuzzlePreset.find(PuzzlePreset.Shape.RECTANGLE, PuzzlePreset.Size.SMALL)).isEmpty();
  }
}
