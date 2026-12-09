package com.craftedbyk.api.puzzle.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.io.InputStream;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Ref ID format v1. The vectors are shared with craftedbyk-web and must never change. */
class RefCodeTest {

  private static JsonNode vectors() throws Exception {
    try (InputStream in = RefCodeTest.class.getResourceAsStream("/refcode-vectors.json")) {
      return JsonMapper.builder().build().readTree(in).get("vectors");
    }
  }

  private static PuzzleSpec spec(JsonNode p) {
    return new PuzzleSpec(
        p.get("seed").asDouble(),
        false,
        p.get("ncols").asInt(),
        p.get("nrows").asInt(),
        p.get("tileRadius").asDouble(),
        p.get("frame").asDouble(),
        p.get("frameCorner").asDouble(),
        p.get("minPieceSize").asInt(),
        p.get("maxPieceSize").asInt(),
        TileShape.valueOf(p.get("shape").asString()),
        PanelShape.valueOf(p.get("panelShape").asString()),
        p.get("panelDiameter").asDouble());
  }

  private static void assertSameSpec(PuzzleSpec a, PuzzleSpec b) {
    assertThat(b.seed).isEqualTo(a.seed);
    assertThat(b.nonDeterministic).isFalse();
    assertThat(b.ncols).isEqualTo(a.ncols);
    assertThat(b.nrows).isEqualTo(a.nrows);
    assertThat(b.tileRadius).isEqualTo(a.tileRadius);
    assertThat(b.frame).isEqualTo(a.frame);
    assertThat(b.frameCorner).isEqualTo(a.frameCorner);
    assertThat(b.minPieceSize).isEqualTo(a.minPieceSize);
    assertThat(b.maxPieceSize).isEqualTo(a.maxPieceSize);
    assertThat(b.shape).isEqualTo(a.shape);
    assertThat(b.panelShape).isEqualTo(a.panelShape);
    assertThat(b.panelDiameter).isEqualTo(a.panelDiameter);
  }

  @Test
  void sharedVectorsEncodeAndDecodeExactly() throws Exception {
    JsonNode vectors = vectors();
    assertThat(vectors.size()).isGreaterThanOrEqualTo(9);
    for (JsonNode v : vectors) {
      PuzzleSpec spec = spec(v.get("params"));
      String id = v.get("id").asString();
      assertThat(RefCode.encode(spec)).as(v.get("name").asString()).isEqualTo(id);
      assertSameSpec(spec, RefCode.decode(id).orElseThrow());
    }
  }

  @Test
  void randomSpecsRoundTrip() {
    Random r = new Random(7);
    TileShape[] shapes = TileShape.values();
    for (int i = 0; i < 500; i++) {
      int ncols = 2 + r.nextInt(249);
      int nrows = 2 + r.nextInt(249);
      int min = 2 + r.nextInt(10);
      double seed =
          switch (i % 3) {
            case 0 -> r.nextInt(100_000_000);
            case 1 -> r.nextDouble() * 1e6 - 5e5;
            default -> -r.nextInt(1000);
          };
      double tile = i % 4 == 0 ? 0.01 + r.nextDouble() * 20 : (1 + r.nextInt(40)) / 2.0;
      PuzzleSpec spec =
          new PuzzleSpec(
              seed,
              false,
              ncols,
              nrows,
              tile,
              r.nextInt(41) / 2.0,
              r.nextInt(21) / 2.0,
              min,
              min + r.nextInt(ncols * nrows - min + 1),
              shapes[r.nextInt(shapes.length)],
              r.nextBoolean() ? PanelShape.CIRCLE : PanelShape.SQUARE,
              10 + r.nextInt(1990));
      assertSameSpec(spec, RefCode.decode(RefCode.encode(spec)).orElseThrow());
    }
  }

  @Test
  void nonDeterministicSpecCannotBeEncoded() {
    PuzzleSpec nd = new PuzzleSpec(1, true, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
    assertThatThrownBy(() -> RefCode.encode(nd)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void damagedIdsAreRejected() throws Exception {
    String id = vectors().get(0).get("id").asString();
    // One changed character: the checksum fails.
    char c = id.charAt(5) == 'A' ? 'B' : 'A';
    assertThat(RefCode.decode(id.substring(0, 5) + c + id.substring(6))).isEmpty();
    // Truncated.
    assertThat(RefCode.decode(id.substring(0, id.length() - 3))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "short", "has space in it", "AQCkQhQU2ATYBJAD+FUEMjze", "=="})
  void malformedIdsAreRejected(String id) {
    assertThat(RefCode.decode(id)).isEmpty();
  }

  @Test
  void otherVersionsAndOutOfRangeValuesAreRejected() {
    // Version 2 with a valid checksum.
    assertThat(RefCode.decode(withChecksum(new byte[] {2, 0, 0, 8, 8, 1, 1, 1, 1, 4, 12})))
        .isEmpty();
    // ncols = 1 (PuzzleSpec range check), valid checksum.
    byte[] small = {1, 0, 0, 1, 8, (byte) 0xd8, 4, (byte) 0xd8, 4, 0, (byte) 0xf8, 0x55, 4, 8};
    assertThat(RefCode.decode(withChecksum(small))).isEmpty();
  }

  private static String withChecksum(byte[] body) {
    byte[] b = java.util.Arrays.copyOf(body, body.length + 2);
    int sum = RefCode.checksum(body, body.length);
    b[body.length] = (byte) (sum >>> 8);
    b[body.length + 1] = (byte) sum;
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  @Test
  void sameSpecGivesSameId() {
    PuzzleSpec a = new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
    PuzzleSpec b = new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
    assertThat(RefCode.encode(a)).isEqualTo(RefCode.encode(b));
  }
}
