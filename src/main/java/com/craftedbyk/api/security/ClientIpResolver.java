package com.craftedbyk.api.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;

/**
 * The client's IP address (PLAN.md sec 5.4). Cloud Run is private and only the gateway Worker can
 * call it, so the Worker's {@code X-Client-IP} (from {@code CF-Connecting-IP}) is trusted. Falls
 * back to the connection's remote address. A value that doesn't look like an IP is ignored.
 */
public class ClientIpResolver {

  public static final String HEADER = "X-Client-IP";
  private static final Pattern IP_LIKE = Pattern.compile("^[0-9A-Fa-f:.]{2,45}$");

  public String resolve(HttpServletRequest request) {
    String header = request.getHeader(HEADER);
    if (header != null) {
      String ip = header.trim();
      if (IP_LIKE.matcher(ip).matches()) {
        return ip;
      }
    }
    return request.getRemoteAddr();
  }
}
