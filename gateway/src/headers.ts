/**
 * Header and cookie rules for the proxy (PLAN.md section 4.4).
 * Request: only allowlisted headers and the app cookies go upstream.
 * Response: Google headers are stripped and Set-Cookie is allowed only for the app cookies.
 * The two operator cookies (PLAN.md 15.5) pass only on /api/ops/*.
 */

/** Request headers forwarded to the API. Authorization is never forwarded. */
export const REQUEST_HEADER_ALLOWLIST: readonly string[] = [
  "content-type",
  "accept",
  "accept-language",
  "origin",
  "access-control-request-method",
  "access-control-request-headers",
  "x-turnstile-token",
  "x-xsrf-token",
  "idempotency-key",
  "stripe-signature",
  "user-agent",
];

export const OPS_PATH_PREFIX = "/api/ops/";

export const SESSION_COOKIE = "__Host-ck_session";
export const XSRF_COOKIE = "__Host-XSRF-TOKEN";
export const ALLOWED_COOKIES: readonly string[] = [SESSION_COOKIE, XSRF_COOKIE];
/** The laser operator's session and its 10-minute sign-in cookie: only on /api/ops/*. */
export const OPS_SESSION_COOKIE = "__Host-ck_ops";
export const OPS_LOGIN_COOKIE = "__Host-ck_ops_login";
export const OPS_COOKIES: readonly string[] = [OPS_SESSION_COOKIE, OPS_LOGIN_COOKIE];
/** Cookies that must be HttpOnly: no script on the page may read them. */
const HTTP_ONLY_COOKIES: readonly string[] = [SESSION_COOKIE, ...OPS_COOKIES];

function cookieNamesFor(pathname: string): readonly string[] {
  return pathname.startsWith(OPS_PATH_PREFIX) ? [...ALLOWED_COOKIES, ...OPS_COOKIES] : ALLOWED_COOKIES;
}

const RESPONSE_HEADERS_STRIPPED: readonly string[] = ["server", "x-cloud-trace-context", "via", "alt-svc"];

/** Returns true if the Origin header is absent or matches the regex. */
export function originAllowed(origin: string | null, pattern: RegExp): boolean {
  return origin === null || pattern.test(origin);
}

/** Keeps only the allowlisted cookies from a Cookie header; returns null if none remain. */
export function filterCookieHeader(cookie: string | null, pathname = ""): string | null {
  if (!cookie) return null;
  const names = cookieNamesFor(pathname);
  const kept = cookie
    .split(";")
    .map((part) => part.trim())
    .filter((part) => {
      const eq = part.indexOf("=");
      return eq > 0 && names.includes(part.slice(0, eq));
    });
  return kept.length > 0 ? kept.join("; ") : null;
}

/**
 * Builds the upstream request headers: the allowlist, the filtered Cookie header, and the
 * headers the Worker sets itself (client IP, proto, request ID, Cloud Run ID token).
 */
export function buildUpstreamHeaders(incoming: Headers, idToken: string, pathname = ""): Headers {
  const out = new Headers();
  for (const name of REQUEST_HEADER_ALLOWLIST) {
    const value = incoming.get(name);
    if (value !== null) out.set(name, value);
  }
  const cookie = filterCookieHeader(incoming.get("cookie"), pathname);
  if (cookie !== null) out.set("cookie", cookie);

  const clientIp = incoming.get("cf-connecting-ip");
  if (clientIp !== null) out.set("x-client-ip", clientIp);
  out.set("x-forwarded-proto", "https");
  const ray = incoming.get("cf-ray");
  if (ray !== null) out.set("x-request-id", ray);
  // Cloud Run checks this header (it leaves Authorization to the app, which never sees it from us).
  out.set("x-serverless-authorization", `Bearer ${idToken}`);
  return out;
}

/**
 * Decides whether a Set-Cookie value may reach the browser. Only the app cookies (the operator
 * cookies only on /api/ops/*), and only with the attributes a __Host- cookie needs: Secure,
 * Path=/, no Domain; the session cookies must also be HttpOnly. Returns the verdict and the cookie
 * name (the name is safe to log; the value is not).
 */
export function allowedSetCookie(value: string, pathname = ""): { allowed: boolean; name: string } {
  const [pair = "", ...attrParts] = value.split(";");
  const eq = pair.indexOf("=");
  const name = eq > 0 ? pair.slice(0, eq).trim() : "";
  const attrs = new Map<string, string>();
  for (const part of attrParts) {
    const t = part.trim();
    if (!t) continue;
    const i = t.indexOf("=");
    const key = (i === -1 ? t : t.slice(0, i)).trim().toLowerCase();
    attrs.set(key, i === -1 ? "" : t.slice(i + 1).trim());
  }
  const ok =
    cookieNamesFor(pathname).includes(name) &&
    attrs.has("secure") &&
    attrs.get("path") === "/" &&
    !attrs.has("domain") &&
    (!HTTP_ONLY_COOKIES.includes(name) || attrs.has("httponly"));
  return { allowed: ok, name };
}

/**
 * Builds the response headers sent to the browser. Returns the headers plus the names of any
 * dropped cookies (names only, for logging; values are never logged).
 */
export function buildClientHeaders(
  upstream: Headers,
  pathname = "",
): { headers: Headers; droppedCookies: string[] } {
  const headers = new Headers();
  upstream.forEach((value, name) => {
    const lower = name.toLowerCase();
    if (lower === "set-cookie" || RESPONSE_HEADERS_STRIPPED.includes(lower)) return;
    headers.append(name, value);
  });

  const droppedCookies: string[] = [];
  let keptCookie = false;
  for (const cookie of upstream.getSetCookie()) {
    const { allowed, name } = allowedSetCookie(cookie, pathname);
    if (allowed) {
      headers.append("set-cookie", cookie);
      keptCookie = true;
    } else {
      droppedCookies.push(name || "(unnamed)");
    }
  }
  if (keptCookie) headers.set("cache-control", "private, no-store");
  headers.set("x-content-type-options", "nosniff");
  return { headers, droppedCookies };
}
