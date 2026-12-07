package com.craftedbyk.api.session;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/** Writes and reads the {@code __Host-ck_session} cookie (PLAN.md sec 5.6). */
public final class SessionCookies {

  public static final String NAME = "__Host-ck_session";
  public static final String NO_STORE = "private, no-store";

  private SessionCookies() {}

  public static String read(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    for (Cookie c : cookies) {
      if (NAME.equals(c.getName())) {
        return c.getValue();
      }
    }
    return null;
  }

  /** HttpOnly; Secure; SameSite=Strict; Path=/; no Domain (required by the __Host- prefix). */
  public static void write(HttpServletResponse response, String value, Duration maxAge) {
    ResponseCookie cookie =
        ResponseCookie.from(NAME, value)
            .httpOnly(true)
            .secure(true)
            .sameSite("Strict")
            .path("/")
            .maxAge(maxAge)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
  }

  /** Clears the cookie (Max-Age=0) with the same attributes, so the browser accepts it. */
  public static void clear(HttpServletResponse response) {
    write(response, "", Duration.ZERO);
  }
}
