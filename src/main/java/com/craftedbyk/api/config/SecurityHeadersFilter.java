package com.craftedbyk.api.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Response headers for an API that serves only JSON and SVG downloads (the site itself is on
 * Cloudflare Pages with its own headers). Spring Security already writes {@code
 * X-Content-Type-Options}, {@code X-Frame-Options}, {@code Strict-Transport-Security} and the
 * default {@code Cache-Control}; this adds the rest. Constructed in {@code SecurityConfig}.
 */
public class SecurityHeadersFilter extends OncePerRequestFilter {

  static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader(
        "Permissions-Policy", "geolocation=(), camera=(), microphone=(), payment=()");
    response.setHeader("Cross-Origin-Resource-Policy", "same-site");
    chain.doFilter(request, response);
  }
}
