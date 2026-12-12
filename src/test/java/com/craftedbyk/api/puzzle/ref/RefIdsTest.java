package com.craftedbyk.api.puzzle.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Ref ID format v2. The keys here are public test values. */
class RefIdsTest {

  private static final String KEY_1 = key("craftedbyk-local-test-refid-key!");
  private static final String KEY_2 = key("craftedbyk-other-test-refid-key!");
  private static final PuzzleSpec SPEC =
      new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
  private static final PuzzleSpec CIRCLE =
      new PuzzleSpec(
          12345.678, false, 19, 19, 6, 9, 4, 4, 30, TileShape.OCTAGONAL, PanelShape.CIRCLE, 110);

  private static String key(String ascii32) {
    return Base64.getEncoder().encodeToString(ascii32.getBytes(StandardCharsets.US_ASCII));
  }

  private static RefIds ids(Map<Integer, String> keys) {
    return new RefIds(new RefIdProperties(keys));
  }

  private static final RefIds ONE = ids(Map.of(1, KEY_1));

  @Test
  void roundTrip() {
    for (PuzzleSpec spec : new PuzzleSpec[] {SPEC, CIRCLE}) {
      String id = ONE.encode(spec);
      RefCodeTest.assertSameSpec(spec, ONE.decode(id).orElseThrow());
    }
  }

  @Test
  void opaqueStableAndShortEnoughForTheQrCode() {
    String id = ONE.encode(SPEC);
    assertThat(ONE.encode(SPEC)).isEqualTo(id);
    assertThat(id).matches("[A-Za-z0-9_-]+").hasSizeBetween(50, 80);
    byte[] raw = Base64.getUrlDecoder().decode(id);
    assertThat(raw[0]).isEqualTo((byte) 2);
    assertThat(raw[1]).isEqualTo((byte) 1);
    // The parameter record is not visible in the ID.
    assertThat(new String(raw, StandardCharsets.ISO_8859_1))
        .doesNotContain(new String(RefCode.toRecord(SPEC), StandardCharsets.ISO_8859_1));
    assertThat(ONE.encode(CIRCLE)).isNotEqualTo(id);
  }

  @Test
  void changedIdsAreRejected() {
    String id = ONE.encode(SPEC);
    for (int i = 0; i < id.length() - 1; i++) {
      char c = id.charAt(i) == 'A' ? 'B' : 'A';
      assertThat(ONE.decode(id.substring(0, i) + c + id.substring(i + 1)))
          .as("char " + i)
          .isEmpty();
    }
    assertThat(ONE.decode(id.substring(0, id.length() - 2))).isEmpty();
  }

  @Test
  void otherKeysAndVersionOneIdsAreRejected() {
    assertThat(ids(Map.of(1, KEY_2)).decode(ONE.encode(SPEC))).isEmpty();
    // A v1 ID (the plain record, base64url) is no longer accepted.
    String v1 = Base64.getUrlEncoder().withoutPadding().encodeToString(RefCode.toRecord(SPEC));
    assertThat(ONE.decode(v1)).isEmpty();
  }

  @Test
  void newestKeyEncodesAndOlderKeysStillDecode() {
    RefIds both = ids(Map.of(1, KEY_1, 2, KEY_2));
    String old = ONE.encode(SPEC);
    String fresh = both.encode(SPEC);
    assertThat(Base64.getUrlDecoder().decode(fresh)[1]).isEqualTo((byte) 2);
    RefCodeTest.assertSameSpec(SPEC, both.decode(old).orElseThrow());
    RefCodeTest.assertSameSpec(SPEC, both.decode(fresh).orElseThrow());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "short", "has space in it", "AQCkQhQU2ATYBJAD-FUEMjze", "=="})
  void malformedIdsAreRejected(String id) {
    assertThat(ONE.decode(id)).isEmpty();
  }

  @Test
  void startsOnlyWithAValidKey() {
    assertThatThrownBy(() -> ids(Map.of())).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(1, ""))).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(1, key("too-short"))))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ids(Map.of(1, "not base64!")))
        .isInstanceOf(IllegalStateException.class);
  }
}
