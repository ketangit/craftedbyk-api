package com.craftedbyk.api.puzzle.ref;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.shop.Material;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * The ref ID (format 1): the short opaque ID in the {@code /r/<id>} link and the QR code that is
 * engraved on each puzzle. It needs no database, and only the API can read it.
 *
 * <p>The record is 8 bytes:
 *
 * <pre>
 * byte 0       format = 1
 * byte 1       catalog revision ({@link RefCatalog})
 * byte 2       entry number: the preset and difficulty in that revision
 * byte 3       material number ({@link RefCatalog#MATERIALS})
 * bytes 4-7    seed, unsigned 32-bit, big-endian
 * </pre>
 *
 * The record is sealed with AES-256 Key Wrap with Padding ({@code AES/KWP/NoPadding}, RFC 5649,
 * NIST SP 800-38F). For 8 bytes, KWP encrypts one AES block: its 8-byte integrity value and the
 * record. The result is 16 bytes. KWP is deterministic, so the same puzzle always gets the same ID
 * and each puzzle has exactly one ID. A changed or made-up ID fails the 64-bit integrity check. The
 * ID is the 16 bytes in base32 (RFC 4648, upper case, no padding): 26 characters, all in the QR
 * alphanumeric set. The ID has no key number: {@link #decode} tries each key, newest first.
 */
@Component
@EnableConfigurationProperties(RefIdProperties.class)
public class RefIds {

  public static final int FORMAT = 1;
  public static final int LENGTH = 26;

  /** The largest seed that an ID can keep. */
  public static final long MAX_SEED = 0xFFFF_FFFFL;

  private static final Pattern ID_FORMAT = Pattern.compile("^[A-Z2-7]{26}$");
  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int RECORD = 8;
  private static final int SEALED = 16;

  /** A decoded ID: the generator input and the material. */
  public record Ref(PuzzleSpec spec, Material material) {}

  /** Key number to the AES key; the highest number makes new IDs. */
  private final TreeMap<Integer, SecretKeySpec> keys = new TreeMap<>();

  public RefIds(RefIdProperties props) {
    for (Map.Entry<Integer, String> e : props.keys().entrySet()) {
      int n = e.getKey();
      if (n < 1 || n > 255) throw new IllegalStateException("ref ID key number must be 1-255");
      byte[] raw;
      try {
        raw = Base64.getDecoder().decode(e.getValue());
      } catch (IllegalArgumentException ex) {
        throw new IllegalStateException("ref ID key " + n + " is not base64");
      }
      if (raw.length != 32) throw new IllegalStateException("ref ID key " + n + " is not 256 bits");
      byte[] aes = hmac(raw, "craftedbyk ref id format 1".getBytes(StandardCharsets.US_ASCII));
      keys.put(n, new SecretKeySpec(aes, "AES"));
      Arrays.fill(raw, (byte) 0);
      Arrays.fill(aes, (byte) 0);
    }
    // Fail closed: without a key the API cannot make or read a ref ID, so it does not start.
    if (keys.isEmpty()) throw new IllegalStateException("app.refid.keys is empty (REFID_KEY_1)");
  }

  /**
   * The ID of a preset puzzle in a material. Empty if the spec is not a preset of the current
   * catalog revision (for example raw parameters on {@code /api/ops}), or if the seed is not a
   * whole number from 0 to {@link #MAX_SEED}.
   */
  public Optional<String> encode(PuzzleSpec spec, Material material) {
    if (spec.nonDeterministic) {
      throw new IllegalArgumentException("encode the resolved seed, not a non-deterministic spec");
    }
    int materialNumber = RefCatalog.MATERIALS.indexOf(material);
    double value = spec.seed;
    // The range check is here, before the cast, so the cast cannot cut the value.
    if (materialNumber < 0 || !(value >= 0 && value <= MAX_SEED) || value != Math.rint(value)) {
      return Optional.empty();
    }
    Optional<Integer> entry = RefCatalog.find(spec);
    if (entry.isEmpty()) return Optional.empty();
    long seed = (long) value;
    byte[] record = new byte[RECORD];
    record[0] = (byte) FORMAT;
    record[1] = (byte) RefCatalog.CURRENT;
    record[2] = (byte) (int) entry.get();
    record[3] = (byte) materialNumber;
    record[4] = (byte) (seed >>> 24);
    record[5] = (byte) (seed >>> 16);
    record[6] = (byte) (seed >>> 8);
    record[7] = (byte) seed;
    return Optional.of(base32(seal(keys.lastEntry().getValue(), record)));
  }

  /** The puzzle of an ID. Empty for any ID that this API did not make. */
  public Optional<Ref> decode(String id) {
    if (id == null || !ID_FORMAT.matcher(id).matches()) return Optional.empty();
    byte[] sealed = unbase32(id);
    if (sealed == null) return Optional.empty();
    for (SecretKeySpec key : keys.descendingMap().values()) {
      byte[] record = open(key, sealed);
      if (record == null) continue; // not made with this key, or changed
      Optional<Ref> ref = read(record);
      if (ref.isPresent()) return ref;
    }
    return Optional.empty();
  }

  /** True for a whole number from 0 to {@link #MAX_SEED}: the seeds that an ID can keep. */
  public static boolean isSeed(double seed) {
    return seed >= 0 && seed <= MAX_SEED && seed == Math.rint(seed);
  }

  private static Optional<Ref> read(byte[] b) {
    if (b.length != RECORD || (b[0] & 0xff) != FORMAT) return Optional.empty();
    List<RefCatalog.Entry> entries = RefCatalog.revision(b[1] & 0xff);
    int entry = b[2] & 0xff;
    int material = b[3] & 0xff;
    if (entry >= entries.size() || material >= RefCatalog.MATERIALS.size()) {
      return Optional.empty();
    }
    long seed =
        ((long) (b[4] & 0xff) << 24) | ((b[5] & 0xff) << 16) | ((b[6] & 0xff) << 8) | (b[7] & 0xff);
    return Optional.of(new Ref(entries.get(entry).spec(seed), RefCatalog.MATERIALS.get(material)));
  }

  /** RFC 4648 base32, upper case, no padding: 16 bytes give 26 characters. */
  static String base32(byte[] data) {
    StringBuilder s = new StringBuilder(LENGTH);
    int buffer = 0;
    int bits = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xff);
      bits += 8;
      while (bits >= 5) {
        s.append(BASE32.charAt((buffer >>> (bits - 5)) & 31));
        bits -= 5;
      }
    }
    if (bits > 0) s.append(BASE32.charAt((buffer << (5 - bits)) & 31));
    return s.toString();
  }

  /** The 16 bytes of a 26-character ID, or null if the last character has extra bits. */
  static byte[] unbase32(String id) {
    byte[] out = new byte[SEALED];
    int buffer = 0;
    int bits = 0;
    int n = 0;
    for (int i = 0; i < id.length(); i++) {
      buffer = (buffer << 5) | BASE32.indexOf(id.charAt(i));
      bits += 5;
      if (bits >= 8) {
        out[n++] = (byte) (buffer >>> (bits - 8));
        bits -= 8;
      }
    }
    // Canonical only: 26 x 5 = 130 bits, so the last 2 bits must be zero.
    if (n != SEALED || (buffer & ((1 << bits) - 1)) != 0) return null;
    return out;
  }

  private static byte[] hmac(byte[] key, byte[] data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** AES-256 KWP of the 8-byte record: 16 bytes. */
  private static byte[] seal(SecretKeySpec key, byte[] record) {
    try {
      Cipher c = Cipher.getInstance("AES/KWP/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, key);
      return c.doFinal(record);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The record of 16 sealed bytes, or null if the integrity check fails with this key. */
  private static byte[] open(SecretKeySpec key, byte[] sealed) {
    Cipher c;
    try {
      c = Cipher.getInstance("AES/KWP/NoPadding");
      c.init(Cipher.DECRYPT_MODE, key);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
    try {
      return c.doFinal(sealed);
    } catch (GeneralSecurityException e) {
      return null;
    }
  }
}
