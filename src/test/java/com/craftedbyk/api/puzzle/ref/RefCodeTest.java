package com.craftedbyk.api.puzzle.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** The parameter record inside a ref ID v2 (layout version 1). */
class RefCodeTest {

  static void assertSameSpec(PuzzleSpec a, PuzzleSpec b) {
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
      assertSameSpec(spec, RefCode.fromRecord(RefCode.toRecord(spec)).orElseThrow());
    }
  }

  @Test
  void nonDeterministicSpecHasNoRecord() {
    PuzzleSpec nd = new PuzzleSpec(1, true, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR);
    assertThatThrownBy(() -> RefCode.toRecord(nd)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void damagedRecordsAreRejected() {
    byte[] record =
        RefCode.toRecord(new PuzzleSpec(42, false, 8, 8, 6, 6, 4, 4, 12, TileShape.CIRCULAR));
    byte[] changed = record.clone();
    changed[3] ^= 1;
    assertThat(RefCode.fromRecord(changed)).isEmpty();
    assertThat(RefCode.fromRecord(Arrays.copyOf(record, record.length - 1))).isEmpty();
    assertThat(RefCode.fromRecord(new byte[0])).isEmpty();
    assertThat(RefCode.fromRecord(null)).isEmpty();
  }

  @Test
  void otherLayoutVersionsAndOutOfRangeValuesAreRejected() {
    assertThat(RefCode.fromRecord(withChecksum(new byte[] {2, 0, 0, 8, 8, 1, 1, 1, 1, 4, 12})))
        .isEmpty();
    // ncols = 1 (PuzzleSpec range check), valid checksum.
    byte[] small = {1, 0, 0, 1, 8, (byte) 0xd8, 4, (byte) 0xd8, 4, 0, (byte) 0xf8, 0x55, 4, 8};
    assertThat(RefCode.fromRecord(withChecksum(small))).isEmpty();
  }

  private static byte[] withChecksum(byte[] body) {
    byte[] b = Arrays.copyOf(body, body.length + 2);
    int sum = RefCode.checksum(body, body.length);
    b[body.length] = (byte) (sum >>> 8);
    b[body.length + 1] = (byte) sum;
    return b;
  }
}
