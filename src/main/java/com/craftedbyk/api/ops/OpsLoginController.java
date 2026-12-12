package com.craftedbyk.api.ops;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The operator's Google sign-in (PLAN.md 15.5): OpenID Connect authorization code with PKCE. The
 * callback always returns to {@code /ops}; there is no return-path parameter.
 */
@RestController
@RequestMapping("/api/ops")
public class OpsLoginController {

  static final String OPS_PAGE = "/ops";
  static final String FAILED_PAGE = "/ops?signin=failed";
  private static final int MAX_PARAM = 2048;
  private static final Logger log = LoggerFactory.getLogger(OpsLoginController.class);

  private final OpsAccess access;
  private final OpsGoogle google;

  public OpsLoginController(OpsAccess access, OpsGoogle google) {
    this.access = access;
    this.google = google;
  }

  @GetMapping("/login")
  public ResponseEntity<Void> login() {
    if (!access.signInAvailable()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ops_not_configured");
    }
    OpsSession sessions = access.sessions();
    OpsSession.Login login =
        new OpsSession.Login(
            sessions.randomToken(), sessions.randomToken(), sessions.randomToken());
    return ResponseEntity.status(HttpStatus.FOUND)
        .header(
            HttpHeaders.LOCATION,
            google
                .authorizationUri(
                    login.state(), login.nonce(), OpsSession.challenge(login.verifier()))
                .toString())
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header(
            HttpHeaders.SET_COOKIE,
            cookie(OpsAccess.LOGIN_COOKIE, sessions.sealLogin(login), OpsSession.LOGIN_TTL, "Lax"))
        .build();
  }

  @GetMapping("/callback")
  public ResponseEntity<Void> callback(
      HttpServletRequest request,
      @RequestParam(required = false) String code,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String error) {
    ResponseEntity.BodyBuilder res =
        ResponseEntity.status(HttpStatus.FOUND)
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            // The login cookie is used once.
            .header(
                HttpHeaders.SET_COOKIE, cookie(OpsAccess.LOGIN_COOKIE, "", Duration.ZERO, "Lax"));
    Optional<String> email = signIn(request, code, state, error);
    if (email.isEmpty()) {
      return res.header(HttpHeaders.LOCATION, FAILED_PAGE).build();
    }
    log.info("Ops sign-in: session started");
    return res.header(HttpHeaders.LOCATION, OPS_PAGE)
        .header(
            HttpHeaders.SET_COOKIE,
            cookie(
                OpsAccess.SESSION_COOKIE,
                access.sessions().issue(email.get()),
                access.sessions().ttl(),
                "Strict"))
        .build();
  }

  private Optional<String> signIn(
      HttpServletRequest request, String code, String state, String error) {
    if (!access.signInAvailable()) {
      return refused("not_configured");
    }
    if (error != null) {
      return refused("google_error");
    }
    if (code == null || state == null || code.length() > MAX_PARAM || state.length() > MAX_PARAM) {
      return refused("parameters");
    }
    Optional<OpsSession.Login> login =
        access.sessions().openLogin(cookieValue(request, OpsAccess.LOGIN_COOKIE));
    if (login.isEmpty()) {
      return refused("login_cookie");
    }
    if (!MessageDigest.isEqual(
        login.get().state().getBytes(StandardCharsets.US_ASCII),
        state.getBytes(StandardCharsets.US_ASCII))) {
      return refused("state");
    }
    Optional<String> email =
        google
            .exchange(code, login.get().verifier())
            .flatMap(token -> google.verify(token, login.get().nonce()));
    if (email.isEmpty()) {
      return Optional.empty(); // OpsGoogle logged the reason
    }
    if (!access.allowed(email.get())) {
      return refused("not_an_operator");
    }
    return email;
  }

  /** What the {@code /ops} page shows in its header. */
  public record OpsMe(String email, Instant expiresAt) {}

  @GetMapping("/me")
  public ResponseEntity<OpsMe> me(HttpServletRequest request) {
    OpsMe me =
        request.getAttribute(OpsAccess.SESSION_ATTRIBUTE) instanceof OpsSession.Session s
            ? new OpsMe(s.email(), s.expiresAt())
            : new OpsMe("local", null); // only with allow-unauthenticated (local profile)
    return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(me);
  }

  @PostMapping("/logout")
  public ResponseEntity<Void> logout() {
    return ResponseEntity.noContent()
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header(
            HttpHeaders.SET_COOKIE, cookie(OpsAccess.SESSION_COOKIE, "", Duration.ZERO, "Strict"))
        .build();
  }

  private static Optional<String> refused(String reason) {
    log.warn("Ops sign-in refused ({})", reason);
    return Optional.empty();
  }

  private static String cookieValue(HttpServletRequest request, String name) {
    if (request.getCookies() != null) {
      for (Cookie c : request.getCookies()) {
        if (name.equals(c.getName())) {
          return c.getValue();
        }
      }
    }
    return null;
  }

  /** A {@code __Host-} cookie: HttpOnly, Secure, Path=/, no Domain. */
  private static String cookie(String name, String value, Duration maxAge, String sameSite) {
    return ResponseCookie.from(name, value)
        .httpOnly(true)
        .secure(true)
        .path("/")
        .sameSite(sameSite)
        .maxAge(maxAge)
        .build()
        .toString();
  }
}
