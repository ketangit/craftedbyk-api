package com.craftedbyk.api.puzzle.ref;

import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Stateless puzzle reference ID: the ID <em>is</em> the generator parameters, so the {@code
 * /ref?<id>} link needs no database. Format v1 is FROZEN: QR codes engraved on puzzles must keep
 * working. A new layout needs a new version byte. {@code craftedbyk-web/lib/refcode.ts} is the
 * second implementation; both pass the same vectors ({@code refcode-vectors.json}).
 *
 * <pre>
 * byte 0   version = 1
 * byte 1   flags: bits 0-1 tile shape (0 CIRCULAR, 1 OCTAGONAL, 2 SQUARE)
 *                 bit 2    panel shape (0 SQUARE, 1 CIRCLE)
 *                 bit 3    seed is float64 (else zigzag varint)
 *                 bit 4    mm fields are float64 (else varint of 0.01 mm)
 *                 bits 5-7 zero
 * seed; ncols, nrows (varint); tileRadius, frame, frameCorner, panelDiameter (mm);
 * minPieceSize, maxPieceSize (varint); 2-byte checksum (low 16 bits of FNV-1a 32, big-endian)
 * </pre>
 *
 * Varints are unsigned LEB128 of at most 5 bytes (values below 2^32). Float64 is IEEE 754
 * big-endian. The result is base64url without padding. The seed is the resolved seed: a decoded
 * spec is always deterministic.
 */
public final class RefCode {

  public static final int VERSION = 1;

  private static final Pattern ID_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{8,96}$");
  private static final long INT32_LIMIT = 1L << 31;
  private static final long UINT32_LIMIT = 1L << 32;
  private static final TileShape[] SHAPES = {
    TileShape.CIRCULAR, TileShape.OCTAGONAL, TileShape.SQUARE
  };

  private RefCode() {}

  /** Encodes a deterministic spec. The caller passes the resolved seed. */
  public static String encode(PuzzleSpec spec) {
    if (spec.nonDeterministic) {
      throw new IllegalArgumentException("encode the resolved seed, not a non-deterministic spec");
    }
    double[] mm = {spec.tileRadius, spec.frame, spec.frameCorner, spec.panelDiameter};
    boolean seedFloat = !isSmallInteger(spec.seed);
    boolean mmFloat = false;
    for (double v : mm) {
      mmFloat |= centi(v) < 0;
    }
    int flags = shapeIndex(spec.shape);
    if (spec.panelShape == PanelShape.CIRCLE) flags |= 1 << 2;
    if (seedFloat) flags |= 1 << 3;
    if (mmFloat) flags |= 1 << 4;

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(VERSION);
    out.write(flags);
    if (seedFloat) {
      writeFloat64(out, spec.seed);
    } else {
      // Exact: isSmallInteger checked that the seed is an integer with |seed| < 2^31.
      long s = Math.round(spec.seed);
      writeVarint(out, s >= 0 ? 2 * s : -2 * s - 1);
    }
    writeVarint(out, spec.ncols);
    writeVarint(out, spec.nrows);
    for (double v : mm) {
      if (mmFloat) {
        writeFloat64(out, v);
      } else {
        writeVarint(out, centi(v));
      }
    }
    writeVarint(out, spec.minPieceSize);
    writeVarint(out, spec.maxPieceSize);
    int sum = checksum(out.toByteArray(), out.size());
    out.write(sum >>> 8);
    out.write(sum & 0xff);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
  }

  /** Decodes an ID. Empty if the format, version, checksum or a value range is not valid. */
  public static Optional<PuzzleSpec> decode(String id) {
    if (id == null || !ID_FORMAT.matcher(id).matches()) return Optional.empty();
    byte[] b;
    try {
      b = Base64.getUrlDecoder().decode(id);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    // Canonical only: one ID for each puzzle (the last character must not carry extra bits).
    if (!Base64.getUrlEncoder().withoutPadding().encodeToString(b).equals(id)) {
      return Optional.empty();
    }
    if (b.length < 4) return Optional.empty();
    int body = b.length - 2;
    int expected = ((b[body] & 0xff) << 8) | (b[body + 1] & 0xff);
    if (checksum(b, body) != expected) return Optional.empty();
    if ((b[0] & 0xff) != VERSION) return Optional.empty();
    int flags = b[1] & 0xff;
    if ((flags & 0b1110_0000) != 0 || (flags & 0b11) > 2) return Optional.empty();
    Reader r = new Reader(b, 2, body);
    try {
      double seed;
      if ((flags & (1 << 3)) != 0) {
        seed = r.float64();
      } else {
        long z = r.varint();
        seed = (z & 1) == 0 ? z / 2 : -(z + 1) / 2;
      }
      long ncols = r.varint();
      long nrows = r.varint();
      double[] mm = new double[4];
      boolean mmFloat = (flags & (1 << 4)) != 0;
      for (int i = 0; i < 4; i++) {
        mm[i] = mmFloat ? r.float64() : r.varint() / 100.0;
      }
      long minPiece = r.varint();
      long maxPiece = r.varint();
      if (!r.atEnd() || !Double.isFinite(seed)) return Optional.empty();
      if (ncols > 250 || nrows > 250 || minPiece > 62_500 || maxPiece > 62_500) {
        return Optional.empty();
      }
      for (double v : mm) {
        if (!Double.isFinite(v)) return Optional.empty();
      }
      PanelShape panel = (flags & (1 << 2)) != 0 ? PanelShape.CIRCLE : PanelShape.SQUARE;
      // A square panel still carries its diameter; PuzzleSpec checks it only for circles.
      if (panel == PanelShape.SQUARE && (mm[3] <= 0 || mm[3] > 2000)) return Optional.empty();
      return Optional.of(
          new PuzzleSpec(
              seed,
              false,
              (int) ncols,
              (int) nrows,
              mm[0],
              mm[1],
              mm[2],
              (int) minPiece,
              (int) maxPiece,
              SHAPES[flags & 0b11],
              panel,
              mm[3]));
    } catch (IllegalArgumentException e) {
      return Optional.empty(); // truncated data or a PuzzleSpec range check
    }
  }

  /** Integer seeds in the signed 32-bit range use a varint; others keep all 64 bits. */
  private static boolean isSmallInteger(double v) {
    return v == Math.rint(v) && Math.abs(v) < INT32_LIMIT && !(v == 0 && 1 / v < 0);
  }

  /** {@code v} in units of 0.01 mm, or -1 if that does not represent {@code v} exactly. */
  private static long centi(double v) {
    if (!(v >= 0) || v * 100 >= UINT32_LIMIT) return -1;
    long r = Math.round(v * 100);
    return r / 100.0 == v ? r : -1;
  }

  private static int shapeIndex(TileShape shape) {
    return switch (shape) {
      case CIRCULAR -> 0;
      case OCTAGONAL -> 1;
      case SQUARE -> 2;
    };
  }

  static int checksum(byte[] data, int length) {
    int h = 0x811c9dc5;
    for (int i = 0; i < length; i++) {
      h ^= data[i] & 0xff;
      h *= 0x01000193;
    }
    return h & 0xffff;
  }

  private static void writeVarint(ByteArrayOutputStream out, long v) {
    if (v < 0 || v >= UINT32_LIMIT) throw new IllegalArgumentException("varint out of range");
    while (v >= 0x80) {
      out.write((int) (v & 0x7f) | 0x80);
      v >>>= 7;
    }
    out.write((int) v);
  }

  private static void writeFloat64(ByteArrayOutputStream out, double v) {
    long bits = Double.doubleToLongBits(v);
    for (int shift = 56; shift >= 0; shift -= 8) {
      out.write((int) (bits >>> shift) & 0xff);
    }
  }

  private static final class Reader {
    private final byte[] b;
    private final int end;
    private int pos;

    Reader(byte[] b, int start, int end) {
      this.b = b;
      this.pos = start;
      this.end = end;
    }

    long varint() {
      long v = 0;
      for (int i = 0; i < 5; i++) {
        if (pos >= end) throw new IllegalArgumentException("truncated");
        int x = b[pos++] & 0xff;
        v |= (long) (x & 0x7f) << (7 * i);
        if ((x & 0x80) == 0) {
          if (v >= UINT32_LIMIT || (i > 0 && x == 0)) {
            throw new IllegalArgumentException("non-canonical varint");
          }
          return v;
        }
      }
      throw new IllegalArgumentException("varint too long");
    }

    double float64() {
      if (end - pos < 8) throw new IllegalArgumentException("truncated");
      long bits = 0;
      for (int i = 0; i < 8; i++) {
        bits = (bits << 8) | (b[pos++] & 0xff);
      }
      return Double.longBitsToDouble(bits);
    }

    boolean atEnd() {
      return pos == end;
    }
  }
}
