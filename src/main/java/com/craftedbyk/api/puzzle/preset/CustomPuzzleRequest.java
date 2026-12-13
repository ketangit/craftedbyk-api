package com.craftedbyk.api.puzzle.preset;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.ref.RefIds;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A custom puzzle as the customer chooses it: shape, size, difficulty and seed. This is the only
 * form that the public endpoints accept ({@code POST /api/puzzle/generate} and custom cart items).
 * The API makes the generator input from the preset, so a customer can order only puzzles that fit
 * the sheet and can be made. Raw generator parameters are accepted only on {@code /api/ops/*}.
 *
 * <p>{@code seed} is required unless {@code nonDeterministic} is true; then the API draws a new
 * seed and returns it. The coaster has no size. Its difficulty is always {@code EXPERT}; when the
 * request leaves it out, the API uses {@code EXPERT}.
 */
public record CustomPuzzleRequest(
    String shape, String size, String difficulty, Double seed, Boolean nonDeterministic) {

  /** A request that names a real preset and an allowed difficulty. */
  public record Choice(
      PuzzlePreset preset, Difficulty difficulty, double seed, boolean nonDeterministic) {

    public PuzzleSpec spec() {
      return preset.spec(difficulty, seed, nonDeterministic);
    }

    /** The same choice with the seed that was used, for the cart and the order. */
    public CustomPuzzleRequest canonical(double seedUsed) {
      return new CustomPuzzleRequest(
          preset.shape().name(),
          preset.size() == null ? null : preset.size().name(),
          difficulty.name(),
          seedUsed,
          false);
    }
  }

  /**
   * Checks the request against the preset table.
   *
   * @throws ResponseStatusException 400 {@code unknown_preset} for an unknown shape or size, or 400
   *     {@code difficulty_not_available} for a difficulty that the preset does not have
   */
  public Choice resolve() {
    boolean random = Boolean.TRUE.equals(nonDeterministic);
    double seedValue = seed == null ? 0 : seed;
    // The ref ID keeps the seed as an unsigned 32-bit number (RefIds.isSeed).
    if (!random && (seed == null || !RefIds.isSeed(seedValue))) {
      throw bad("invalid_seed");
    }
    PuzzlePreset.Shape s = parse(PuzzlePreset.Shape.class, shape, "unknown_preset");
    PuzzlePreset.Size z =
        s == PuzzlePreset.Shape.COASTER && size == null
            ? null
            : parse(PuzzlePreset.Size.class, size, "unknown_preset");
    PuzzlePreset preset = PuzzlePreset.find(s, z).orElseThrow(() -> bad("unknown_preset"));
    Difficulty d =
        s == PuzzlePreset.Shape.COASTER && difficulty == null
            ? Difficulty.EXPERT
            : parse(Difficulty.class, difficulty, "difficulty_not_available");
    if (!preset.allows(d)) {
      throw bad("difficulty_not_available");
    }
    return new Choice(preset, d, seedValue, random);
  }

  private static <E extends Enum<E>> E parse(Class<E> type, String value, String error) {
    if (value == null) {
      throw bad(error);
    }
    try {
      return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      // do not reflect the value that the client sent
      throw bad(error);
    }
  }

  private static ResponseStatusException bad(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
