package com.craftedbyk.api.ops;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Grants {@code /api/ops/**} only with a valid operator session cookie (PLAN.md 15.5): a correct
 * signature, not expired, and an email that is still on the allowlist. Fails closed: without the
 * complete sign-in configuration, no request gets access.
 */
public final class OpsAccess implements AuthorizationManager<RequestAuthorizationContext> {

  public static final String SESSION_COOKIE = "__Host-ck_ops";
  public static final String LOGIN_COOKIE = "__Host-ck_ops_login";
  static final String SESSION_ATTRIBUTE = OpsAccess.class.getName() + ".session";

  private static final Logger log = LoggerFactory.getLogger(OpsAccess.class);

  private final OpsSession sessions; // null: closed
  private final Set<String> allowedEmails;
  private final boolean allowUnauthenticated;

  OpsAccess(OpsSession sessions, Set<String> allowedEmails, boolean allowUnauthenticated) {
    this.sessions = sessions;
    this.allowedEmails = Set.copyOf(allowedEmails);
    this.allowUnauthenticated = allowUnauthenticated;
  }

  /**
   * Builds the check from the properties. {@code localProfile} must be true for {@code
   * allowUnauthenticated}; if not, start-up fails so a production misconfiguration is loud.
   */
  public static OpsAccess create(OpsProperties props, boolean localProfile, Clock clock) {
    if (props.allowUnauthenticated()) {
      if (!localProfile) {
        throw new IllegalStateException(
            "app.ops.allow-unauthenticated is permitted only with the local profile");
      }
      log.warn("Ops endpoints are open without sign-in (local profile)");
      return new OpsAccess(null, Set.of(), true);
    }
    if (!props.signInConfigured()) {
      log.info("Ops endpoints are closed: the operator sign-in is not configured");
      return new OpsAccess(null, Set.of(), false);
    }
    return new OpsAccess(
        new OpsSession(props.sessionKeyBytes(), props.sessionTtl(), clock),
        Set.copyOf(props.allowedEmails()),
        false);
  }

  boolean signInAvailable() {
    return sessions != null;
  }

  boolean openWithoutSignIn() {
    return allowUnauthenticated;
  }

  OpsSession sessions() {
    return sessions;
  }

  boolean allowed(String email) {
    return email != null && allowedEmails.contains(email);
  }

  /** The verified session of this request, if it has one. */
  Optional<OpsSession.Session> session(HttpServletRequest request) {
    if (sessions == null || request.getCookies() == null) {
      return Optional.empty();
    }
    for (Cookie c : request.getCookies()) {
      if (SESSION_COOKIE.equals(c.getName())) {
        return sessions.verify(c.getValue()).filter(s -> allowed(s.email()));
      }
    }
    return Optional.empty();
  }

  @Override
  public AuthorizationResult authorize(
      Supplier<? extends Authentication> authentication, RequestAuthorizationContext context) {
    if (allowUnauthenticated) {
      return new AuthorizationDecision(true);
    }
    HttpServletRequest request = context.getRequest();
    Optional<OpsSession.Session> session = session(request);
    session.ifPresent(s -> request.setAttribute(SESSION_ATTRIBUTE, s));
    return new AuthorizationDecision(session.isPresent());
  }
}
