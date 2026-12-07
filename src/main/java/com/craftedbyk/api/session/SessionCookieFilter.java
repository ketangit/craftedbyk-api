package com.craftedbyk.api.session;

import com.craftedbyk.api.security.JsonErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves {@code __Host-ck_session} for every {@code /api/} request (PLAN.md sec 5.6):
 *
 * <ul>
 *   <li>valid cookie: binds the session to the request;
 *   <li>unknown, malformed or expired cookie: clears it ({@code Max-Age=0});
 *   <li>any request carrying the cookie gets {@code Cache-Control: private, no-store};
 *   <li>a state-changing request with a session must come from a credentialed origin (sec 5.6 CSRF
 *       point 2) when it sends an {@code Origin} header.
 * </ul>
 *
 * Constructed in {@code SecurityConfig}, not a bean, so it isn't also registered as a servlet
 * filter.
 */
public class SessionCookieFilter extends OncePerRequestFilter {

  private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

  private final SessionService sessions;
  private final SessionProperties props;
  private final Set<String> credentialedOrigins;

  public SessionCookieFilter(
      SessionService sessions, SessionProperties props, Set<String> credentialedOrigins) {
    this.sessions = sessions;
    this.props = props;
    this.credentialedOrigins = Set.copyOf(credentialedOrigins);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String cookie = SessionCookies.read(request);
    byte[] idHash = null;
    if (cookie != null) {
      response.setHeader(HttpHeaders.CACHE_CONTROL, SessionCookies.NO_STORE);
      idHash = sessions.resolve(cookie).map(WebSession::idHash).orElse(null);
      if (idHash == null) {
        SessionCookies.clear(response);
      }
    }
    if (idHash != null && !SAFE_METHODS.contains(request.getMethod())) {
      String origin = request.getHeader(HttpHeaders.ORIGIN);
      if (origin != null && !credentialedOrigins.contains(origin)) {
        JsonErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "origin_not_allowed");
        return;
      }
    }
    new SessionContext(sessions, props, response, idHash).bind(request);
    chain.doFilter(request, response);
  }
}
