package com.craftedbyk.api.session;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/session}: issues the CSRF cookie. Never creates a session by itself. */
@RestController
public class SessionController {

  @GetMapping("/api/session")
  public ResponseEntity<Void> session(HttpServletRequest request) {
    CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
    if (token != null) {
      token.getToken(); // loads the deferred token, so the repository writes the cookie
    }
    return ResponseEntity.noContent()
        .header(HttpHeaders.CACHE_CONTROL, SessionCookies.NO_STORE)
        .build();
  }
}
