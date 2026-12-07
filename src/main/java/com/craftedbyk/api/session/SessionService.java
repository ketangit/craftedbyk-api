package com.craftedbyk.api.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Server-side cookie sessions (PLAN.md sec 5.6): 256-bit random IDs, only their SHA-256 stored,
 * sliding idle timeout plus an absolute cap, created lazily, rotated on order.
 *
 * <p>Plain SQL through {@link JdbcClient}: two tables and one filter are simpler to audit than a
 * session framework.
 */
@Service
public class SessionService {

  /** 32 random bytes, base64url without padding. */
  private static final Pattern COOKIE_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

  private final JdbcClient jdbc;
  private final SessionProperties props;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public SessionService(JdbcClient jdbc, SessionProperties props, Clock clock) {
    this.jdbc = jdbc;
    this.props = props;
    this.clock = clock;
  }

  /** A newly issued session: the raw cookie value (never stored) and its hash. */
  public record IssuedSession(String cookieValue, byte[] idHash) {}

  /**
   * Looks up a session by its raw cookie value. Returns empty for malformed, unknown or expired
   * values (expired rows are deleted). Touches {@code last_seen_at} at most once per touch
   * interval.
   */
  @Transactional
  public Optional<WebSession> resolve(String cookieValue) {
    if (cookieValue == null || !COOKIE_FORMAT.matcher(cookieValue).matches()) {
      return Optional.empty();
    }
    byte[] hash = hash(cookieValue);
    Optional<WebSession> found =
        jdbc.sql(
                "select id_hash, created_at, last_seen_at, expires_at from web_session where id_hash = ?")
            .param(hash)
            .query((rs, n) ->
                new WebSession(
                    rs.getBytes(1),
                    rs.getTimestamp(2).toInstant(),
                    rs.getTimestamp(3).toInstant(),
                    rs.getTimestamp(4).toInstant()))
            .optional();
    if (found.isEmpty()) {
      return Optional.empty();
    }
    WebSession s = found.get();
    Instant now = clock.instant();
    if (isExpired(s, now)) {
      delete(hash);
      return Optional.empty();
    }
    if (s.lastSeenAt().plus(props.touchInterval()).isBefore(now)) {
      jdbc.sql("update web_session set last_seen_at = ? where id_hash = ?")
          .param(Timestamp.from(now))
          .param(hash)
          .update();
      s = new WebSession(s.idHash(), s.createdAt(), now, s.expiresAt());
    }
    return Optional.of(s);
  }

  /** Creates a session. Purges a small batch of expired rows first (no scheduler at min 0). */
  @Transactional
  public IssuedSession create() {
    purgeExpired();
    byte[] raw = new byte[32];
    random.nextBytes(raw);
    String cookieValue = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    byte[] hash = hash(cookieValue);
    Instant now = clock.instant();
    jdbc.sql(
            "insert into web_session (id_hash, created_at, last_seen_at, expires_at) values (?, ?, ?, ?)")
        .param(hash)
        .param(Timestamp.from(now))
        .param(Timestamp.from(now))
        .param(Timestamp.from(now.plus(props.absoluteTimeout())))
        .update();
    return new IssuedSession(cookieValue, hash);
  }

  /** Replaces a session with a new one; the old row (and its cart) is deleted. */
  @Transactional
  public IssuedSession rotate(byte[] oldHash) {
    delete(oldHash);
    return create();
  }

  public void delete(byte[] idHash) {
    jdbc.sql("delete from web_session where id_hash = ?").param(idHash).update();
  }

  boolean isExpired(WebSession s, Instant now) {
    return !now.isBefore(s.expiresAt()) || !now.isBefore(s.lastSeenAt().plus(props.idleTimeout()));
  }

  void purgeExpired() {
    Instant now = clock.instant();
    List<byte[]> expired =
        jdbc.sql(
                "select id_hash from web_session where expires_at <= ? or last_seen_at <= ?"
                    + " fetch first ? rows only")
            .param(Timestamp.from(now))
            .param(Timestamp.from(now.minus(props.idleTimeout())))
            .param(props.purgeBatchSize())
            .query((rs, n) -> rs.getBytes(1))
            .list();
    expired.forEach(this::delete);
  }

  /** SHA-256 of the cookie value: what the database stores. */
  public static byte[] hash(String cookieValue) {
    try {
      return MessageDigest.getInstance("SHA-256")
          .digest(cookieValue.getBytes(StandardCharsets.US_ASCII));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
