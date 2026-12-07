package com.craftedbyk.api.session;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;

/**
 * The session for one request, set by {@link SessionCookieFilter}. Controllers call {@link
 * #current()} to read it and {@link #getOrCreate()} only on the first cart write (lazy creation).
 */
public final class SessionContext {

  private static final String ATTRIBUTE = SessionContext.class.getName();

  private final SessionService sessions;
  private final SessionProperties props;
  private final HttpServletResponse response;
  private byte[] idHash;

  SessionContext(
      SessionService sessions,
      SessionProperties props,
      HttpServletResponse response,
      byte[] idHash) {
    this.sessions = sessions;
    this.props = props;
    this.response = response;
    this.idHash = idHash;
  }

  void bind(HttpServletRequest request) {
    request.setAttribute(ATTRIBUTE, this);
  }

  public static SessionContext of(HttpServletRequest request) {
    Object ctx = request.getAttribute(ATTRIBUTE);
    if (!(ctx instanceof SessionContext sc)) {
      throw new IllegalStateException("SessionCookieFilter did not run for this request");
    }
    return sc;
  }

  /** The current session's hash, if the request carried a valid session cookie. */
  public Optional<byte[]> current() {
    return Optional.ofNullable(idHash).map(byte[]::clone);
  }

  /** Returns the current session, creating one (and setting the cookie) if there is none. */
  public byte[] getOrCreate() {
    if (idHash == null) {
      SessionService.IssuedSession issued = sessions.create();
      SessionCookies.write(response, issued.cookieValue(), props.absoluteTimeout());
      idHash = issued.idHash();
    }
    return idHash.clone();
  }

  /** Rotates the session (new ID, old row and its cart deleted) and returns the new hash. */
  public byte[] rotate() {
    SessionService.IssuedSession issued =
        idHash == null ? sessions.create() : sessions.rotate(idHash);
    SessionCookies.write(response, issued.cookieValue(), props.absoluteTimeout());
    idHash = issued.idHash();
    return idHash.clone();
  }
}
