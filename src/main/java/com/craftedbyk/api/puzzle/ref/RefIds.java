package com.craftedbyk.api.puzzle.ref;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Ref ID format v2: the opaque ID in the {@code /ref?<id>} link and the QR code. Only the API can
 * read it, so the link does not show the generator parameters.
 *
 * <pre>
 * byte 0      version = 2
 * byte 1      key number n (app.refid.keys.n)
 * bytes 2-13  nonce = first 12 bytes of HMAC-SHA256(nonce key, record)
 * rest        AES-256-GCM(encryption key, nonce, aad = bytes 0-1) of the record, 16-byte tag
 * </pre>
 *
 * The record is the {@link RefCode} parameter record. The nonce comes from the record (synthetic
 * IV), so the same puzzle always gets the same ID; the decoder checks it again, so each puzzle has
 * exactly one valid ID. The nonce key and the encryption key are derived from key n with
 * HMAC-SHA256. The ID is base64url without padding.
 */
@Component
@EnableConfigurationProperties(RefIdProperties.class)
public class RefIds {

  public static final int VERSION = 2;

  private static final Pattern ID_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{40,200}$");
  private static final int NONCE = 12;
  private static final int TAG_BITS = 128;

  private final TreeMap<Integer, Keys> keys = new TreeMap<>();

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
      keys.put(
          n, new Keys(derive(raw, "craftedbyk refid nonce"), derive(raw, "craftedbyk refid enc")));
      Arrays.fill(raw, (byte) 0);
    }
    // Fail closed: without a key the API cannot make or read a ref ID, so it does not start.
    if (keys.isEmpty()) throw new IllegalStateException("app.refid.keys is empty (REFID_KEY_1)");
  }

  /** The v2 ID of a deterministic spec, made with the highest key number. */
  public String encode(PuzzleSpec spec) {
    byte[] record = RefCode.toRecord(spec);
    int n = keys.lastKey();
    Keys k = keys.get(n);
    byte[] head = {(byte) VERSION, (byte) n};
    byte[] nonce = Arrays.copyOf(hmac(k.nonce(), record), NONCE);
    byte[] sealed = gcm(Cipher.ENCRYPT_MODE, k.enc(), nonce, head, record);
    byte[] id = new byte[2 + NONCE + sealed.length];
    System.arraycopy(head, 0, id, 0, 2);
    System.arraycopy(nonce, 0, id, 2, NONCE);
    System.arraycopy(sealed, 0, id, 2 + NONCE, sealed.length);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(id);
  }

  /** The spec of a v2 ID. Empty for any ID that this API did not make. */
  public Optional<PuzzleSpec> decode(String id) {
    if (id == null || !ID_FORMAT.matcher(id).matches()) return Optional.empty();
    byte[] b;
    try {
      b = Base64.getUrlDecoder().decode(id);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    // Canonical only: the last character must not carry extra bits.
    if (!Base64.getUrlEncoder().withoutPadding().encodeToString(b).equals(id)) {
      return Optional.empty();
    }
    if (b.length < 2 + NONCE + TAG_BITS / 8 + 4 || (b[0] & 0xff) != VERSION) {
      return Optional.empty();
    }
    Keys k = keys.get(b[1] & 0xff);
    if (k == null) return Optional.empty();
    byte[] head = Arrays.copyOf(b, 2);
    byte[] nonce = Arrays.copyOfRange(b, 2, 2 + NONCE);
    byte[] record;
    try {
      record =
          gcm(
              Cipher.DECRYPT_MODE,
              k.enc(),
              nonce,
              head,
              Arrays.copyOfRange(b, 2 + NONCE, b.length));
    } catch (IllegalStateException e) {
      return Optional.empty(); // wrong tag: not made with this key, or changed
    }
    if (!MessageDigest.isEqual(nonce, Arrays.copyOf(hmac(k.nonce(), record), NONCE))) {
      return Optional.empty();
    }
    return RefCode.fromRecord(record);
  }

  private record Keys(byte[] nonce, byte[] enc) {}

  private static byte[] derive(byte[] key, String label) {
    return hmac(key, label.getBytes(StandardCharsets.US_ASCII));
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

  private static byte[] gcm(int mode, byte[] key, byte[] nonce, byte[] aad, byte[] data) {
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
      c.updateAAD(aad);
      return c.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
