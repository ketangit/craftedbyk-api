package com.craftedbyk.api.puzzle.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.preset.Difficulty;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.shop.Material;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Ref ID format 1. The keys here are public test values. */
class RefIdsTest {

  private static final String KEY_1 = key("craftedbyk-local-test-refid-key!");
  private static final String KEY_2 = key("craftedbyk-other-test-refid-key!");

  private static String key(String ascii32) {
    return Base64.getEncoder().encodeToString(ascii32.getBytes(StandardCharsets.US_ASCII));
  }

  private static RefIds ids(Map<Integer, String> keys) {
    return new RefIds(new RefIdProperties(keys));
  }

  private static final RefIds ONE = ids(Map.of(1, KEY_1));

  private static PuzzleSpec preset(PuzzlePreset p, Difficulty d, double seed) {
    return p.spec(d, seed, false);
  }

  private static void assertSameSpec(PuzzleSpec expected, PuzzleSpec actual) {
    assertThat(actual.seed).isEqualTo(expected.seed);
    assertThat(actual.nonDeterministic).isFalse();
    assertThat(actual.ncols).isEqualTo(expected.ncols);
    assertThat(actual.nrows).isEqualTo(expected.nrows);
    assertThat(actual.tileRadius).isEqualTo(expected.tileRadius);
    assertThat(actual.frame).isEqualTo(expected.frame);
    assertThat(actual.frameCorner).isEqualTo(expected.frameCorner);
    assertThat(actual.minPieceSize).isEqualTo(expected.minPieceSize);
    assertThat(actual.maxPieceSize).isEqualTo(expected.maxPieceSize);
    assertThat(actual.shape).isEqualTo(expected.shape);
    assertThat(actual.panelShape).isEqualTo(expected.panelShape);
    assertThat(actual.panelDiameter).isEqualTo(expected.panelDiameter);
  }

  @Test
  void everyPresetDifficultyAndMaterialRoundTrips() {
    Set<String> seen = new HashSet<>();
    for (PuzzlePreset p : PuzzlePreset.values()) {
      for (Difficulty d : Difficulty.values()) {
        if (!p.allows(d)) continue;
        for (Material m : Material.values()) {
          for (double seed : new double[] {0, 1, 4242, 99_999_999, RefIds.MAX_SEED}) {
            PuzzleSpec spec = preset(p, d, seed);
            String id = ONE.encode(spec, m).orElseThrow();
            assertThat(seen.add(id)).as("unique ID").isTrue();
            RefIds.Ref ref = ONE.decode(id).orElseThrow();
            assertSameSpec(spec, ref.spec());
            assertThat(ref.material()).isEqualTo(m);
          }
        }
      }
    }
  }

  @Test
  void the26CharacterIdFitsTheQrAlphanumericSetAndIsStable() {
    PuzzleSpec spec = preset(PuzzlePreset.SQUARE_SMALL, Difficulty.EXPERT, 4242);
    String id = ONE.encode(spec, Material.BIRCH_PLY_COLORED).orElseThrow();
    assertThat(id).matches("[A-Z2-7]{26}").hasSize(RefIds.LENGTH);
    assertThat(ONE.encode(spec, Material.BIRCH_PLY_COLORED)).contains(id);
    assertThat(ONE.encode(spec, Material.BIRCH_PLY).orElseThrow()).isNotEqualTo(id);
    // Opaque: the next seed gives an unrelated ID.
    String next =
        ONE.encode(preset(PuzzlePreset.SQUARE_SMALL, Difficulty.EXPERT, 4243), Material.BIRCH_PLY)
            .orElseThrow();
    int same = 0;
    for (int i = 0; i < RefIds.LENGTH; i++) if (id.charAt(i) == next.charAt(i)) same++;
    assertThat(same).isLessThan(8);
  }

  @Test
  void base32IsRfc4648() {
    // RFC 4648 test vector "foobar" = MZXW6YTBOI; 16 zero bytes = 26 x "A".
    assertThat(RefIds.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
    assertThat(RefIds.base32(new byte[16])).isEqualTo("A".repeat(26));
    byte[] all = new byte[16];
    for (int i = 0; i < 16; i++) all[i] = (byte) (i * 17 + 3);
    assertThat(RefIds.unbase32(RefIds.base32(all))).isEqualTo(all);
  }

  @Test
  void notAPresetOrNotAWholeSeedHasNoId() {
    PuzzleSpec raw = new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
    assertThat(ONE.encode(raw, Material.BIRCH_PLY_COLORED)).isEmpty();
    PuzzleSpec good = preset(PuzzlePreset.SQUARE_LARGE, Difficulty.HARD, 7);
    for (double seed : new double[] {-1, 1.5, RefIds.MAX_SEED + 1, 1e300}) {
      PuzzleSpec s = preset(PuzzlePreset.SQUARE_LARGE, Difficulty.HARD, seed);
      assertThat(ONE.encode(s, Material.BIRCH_PLY)).as("seed %s", seed).isEmpty();
    }
    assertThat(ONE.encode(good, Material.BIRCH_PLY)).isPresent();
    assertThatThrownBy(() ->
            ONE.encode(
                PuzzlePreset.SQUARE_LARGE.spec(Difficulty.HARD, 7, true), Material.BIRCH_PLY))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aChangedIdIsRejected() {
    String id =
        ONE.encode(preset(PuzzlePreset.COASTER, Difficulty.EXPERT, 12345), Material.BIRCH_PLY)
            .orElseThrow();
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    // Every one-character change of the first 25 characters (the last one also carries 2 zero
    // bits).
    for (int i = 0; i < RefIds.LENGTH - 1; i++) {
      for (char c : alphabet.toCharArray()) {
        if (c == id.charAt(i)) continue;
        String changed = id.substring(0, i) + c + id.substring(i + 1);
        assertThat(ONE.decode(changed)).as(changed).isEmpty();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "AAAAAAAAAAAAAAAAAAAAAAAAAA",
        "aaaaaaaaaaaaaaaaaaaaaaaaaa",
        "AAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAA01",
        "AAAAAAAAAAAAAAAAAAAAAAAAAB",
        "AQBUCAjYBNgEkAP4VQQMD8o-old_format_id_000000000000"
      })
  void foreignOrMalformedIdsAreRejected(String id) {
    assertThat(ONE.decode(id)).isEmpty();
  }

  @Test
  void lowerCaseIsNotTheSameId() {
    String id =
        ONE.encode(preset(PuzzlePreset.SQUARE_MEDIUM, Difficulty.EASY, 5), Material.BIRCH_PLY)
            .orElseThrow();
    assertThat(ONE.decode(id.toLowerCase())).isEmpty();
  }

  @Test
  void keyRotationMakesNewIdsWithTheNewestKeyAndReadsOldOnes() {
    PuzzleSpec spec = preset(PuzzlePreset.RECTANGLE_LARGE, Difficulty.EASY, 77);
    String old = ONE.encode(spec, Material.BIRCH_PLY_COLORED).orElseThrow();
    RefIds both = ids(Map.of(1, KEY_1, 2, KEY_2));
    String fresh = both.encode(spec, Material.BIRCH_PLY_COLORED).orElseThrow();
    assertThat(fresh).isNotEqualTo(old);
    assertSameSpec(spec, both.decode(old).orElseThrow().spec());
    assertSameSpec(spec, both.decode(fresh).orElseThrow().spec());
    // An ID from an unknown key is rejected.
    assertThat(ids(Map.of(2, KEY_2)).decode(old)).isEmpty();
  }

  @Test
  void badKeysStopTheStart() {
    assertThatThrownBy(() -> ids(Map.of())).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(1, "not base64!")))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(1, key("short"))))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(0, KEY_1))).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void seedRange() {
    assertThat(RefIds.isSeed(0)).isTrue();
    assertThat(RefIds.isSeed(RefIds.MAX_SEED)).isTrue();
    assertThat(RefIds.isSeed(-1)).isFalse();
    assertThat(RefIds.isSeed(0.5)).isFalse();
    assertThat(RefIds.isSeed(RefIds.MAX_SEED + 1)).isFalse();
    assertThat(RefIds.isSeed(Double.NaN)).isFalse();
    assertThat(RefIds.isSeed(Double.POSITIVE_INFINITY)).isFalse();
  }
}
