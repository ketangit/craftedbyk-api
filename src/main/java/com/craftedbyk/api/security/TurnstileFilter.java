package com.craftedbyk.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Requires a valid {@code X-Turnstile-Token} on {@code POST /api/orders} and {@code POST
 * /api/puzzle/export} (PLAN.md sec 5.3). Missing or invalid: {@code 403
 * {"error":"turnstile_failed"}}. Other methods (including OPTIONS preflights) pass. Constructed in
 * {@code SecurityConfig}.
 */
public class TurnstileFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Turnstile-Token";
  static final Set<String> PROTECTED_POST_PATHS = Set.of("/api/orders", "/api/puzzle/export");

  private final TurnstileVerificationService verifier;
  private final ClientIpResolver ipResolver;

  public TurnstileFilter(TurnstileVerificationService verifier, ClientIpResolver ipResolver) {
    this.verifier = verifier;
    this.ipResolver = ipResolver;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !("POST".equals(request.getMethod())
        && PROTECTED_POST_PATHS.contains(request.getRequestURI()));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String token = request.getHeader(HEADER);
    if (token == null || !verifier.verify(token, ipResolver.resolve(request))) {
      JsonErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "turnstile_failed");
      return;
    }
    chain.doFilter(request, response);
  }
}
