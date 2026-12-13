package com.craftedbyk.api.puzzle.ref;

import java.util.Map;
import java.util.TreeMap;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The keys of the ref ID (format 1). The API makes new IDs with the highest number and reads an ID
 * with any of them.
 *
 * @param keys key number to a base64 256-bit key. Production: {@code REFID_KEY_<n>} from Secret
 *     Manager {@code refid-key:<n>} (design-spec infra). A new key gets the next number; never
 *     remove a key, because the QR codes on sold puzzles need it.
 */
@ConfigurationProperties("app.refid")
public record RefIdProperties(Map<Integer, String> keys) {

  public RefIdProperties {
    TreeMap<Integer, String> clean = new TreeMap<>();
    if (keys != null) {
      keys.forEach((n, v) -> {
        if (v != null && !v.isBlank()) clean.put(n, v.trim());
      });
    }
    keys = clean;
  }
}
