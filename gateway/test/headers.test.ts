import { describe, expect, it } from "vitest";
import {
  allowedSetCookie,
  buildClientHeaders,
  buildUpstreamHeaders,
  filterCookieHeader,
  originAllowed,
} from "../src/headers";

const ORIGIN = /^https:\/\/([a-z0-9-]+\.)?craftedbyk\.com$/;

describe("originAllowed (same regex as wrangler.toml)", () => {
  it.each([
    ["https://craftedbyk.com", true],
    ["https://layerframe.craftedbyk.com", true],
    ["http://craftedbyk.com", false],
    ["https://evilcraftedbyk.com", false],
    ["https://a.b.craftedbyk.com", false],
    ["https://craftedbyk.com.evil.example", false],
    ["https://craftedbyk.com:8443", false],
    ["null", false],
  ])("%s -> %s", (origin, expected) => {
    expect(originAllowed(origin, ORIGIN)).toBe(expected);
  });

  it("passes a request without Origin (same-origin GET, webhooks)", () => {
    expect(originAllowed(null, ORIGIN)).toBe(true);
  });
});

describe("filterCookieHeader", () => {
  it("keeps only the two app cookies", () => {
    expect(
      filterCookieHeader("__cf_bm=abc; __Host-ck_session=s1; cf_clearance=x; __Host-XSRF-TOKEN=t1; other=y"),
    ).toBe("__Host-ck_session=s1; __Host-XSRF-TOKEN=t1");
  });

  it("returns null when nothing is left", () => {
    expect(filterCookieHeader("__cf_bm=abc; cf_clearance=x")).toBeNull();
    expect(filterCookieHeader(null)).toBeNull();
  });

  it("does not match by prefix", () => {
    expect(filterCookieHeader("__Host-ck_session_evil=1; x__Host-XSRF-TOKEN=2")).toBeNull();
  });
});

describe("buildUpstreamHeaders", () => {
  const incoming = new Headers({
    authorization: "Bearer user-supplied",
    cookie: "__cf_bm=abc; __Host-ck_session=s1",
    "content-type": "application/json",
    "x-xsrf-token": "t1",
    "x-turnstile-token": "ts",
    "cf-connecting-ip": "203.0.113.7",
    "cf-ray": "8abc123-IAD",
    "x-forwarded-for": "198.51.100.1",
    "x-client-ip": "spoofed",
    "x-serverless-authorization": "Bearer spoofed",
    "cf-ipcountry": "US",
    host: "craftedbyk.com",
  });
  const out = buildUpstreamHeaders(incoming, "id-token-1");

  it("never forwards Authorization or Cloudflare headers", () => {
    expect(out.has("authorization")).toBe(false);
    expect(out.has("cf-ipcountry")).toBe(false);
    expect(out.has("cf-connecting-ip")).toBe(false);
    expect(out.has("x-forwarded-for")).toBe(false);
    expect(out.has("host")).toBe(false);
  });

  it("forwards allowlisted headers and the filtered cookie", () => {
    expect(out.get("content-type")).toBe("application/json");
    expect(out.get("x-xsrf-token")).toBe("t1");
    expect(out.get("x-turnstile-token")).toBe("ts");
    expect(out.get("cookie")).toBe("__Host-ck_session=s1");
  });

  it("sets client IP, proto, request ID and the Cloud Run token itself (client values ignored)", () => {
    expect(out.get("x-client-ip")).toBe("203.0.113.7");
    expect(out.get("x-forwarded-proto")).toBe("https");
    expect(out.get("x-request-id")).toBe("8abc123-IAD");
    expect(out.get("x-serverless-authorization")).toBe("Bearer id-token-1");
  });
});

describe("Cloudflare Access assertion", () => {
  const incoming = new Headers({
    "cf-access-jwt-assertion": "access-jwt",
    cookie: "CF_Authorization=access-jwt; __Host-XSRF-TOKEN=t1",
  });

  it("goes upstream only for the operator paths", () => {
    expect(buildUpstreamHeaders(incoming, "id", "/api/ops/puzzle.svg").get("cf-access-jwt-assertion")).toBe(
      "access-jwt",
    );
    expect(buildUpstreamHeaders(incoming, "id", "/api/ops/orders/abc").get("cf-access-jwt-assertion")).toBe(
      "access-jwt",
    );
  });

  it.each(["/api/orders", "/api/puzzle/generate", "/api/opsx/orders/abc", "/api/ops", ""])(
    "is removed on %s",
    (path) => {
      expect(buildUpstreamHeaders(incoming, "id", path).has("cf-access-jwt-assertion")).toBe(false);
    },
  );

  it("never forwards the CF_Authorization cookie", () => {
    expect(buildUpstreamHeaders(incoming, "id", "/api/ops/puzzle.svg").get("cookie")).toBe("__Host-XSRF-TOKEN=t1");
  });
});

describe("allowedSetCookie", () => {
  it.each([
    ["__Host-ck_session=s; Path=/; Secure; HttpOnly; SameSite=Strict", true],
    ["__Host-XSRF-TOKEN=t; Path=/; Secure; SameSite=Strict", true],
    ["__Host-XSRF-TOKEN=t; path=/; secure", true],
    ["__Host-ck_session=s; Path=/; Secure; SameSite=Strict", false], // session must be HttpOnly
    ["__Host-ck_session=s; Path=/; HttpOnly", false], // not Secure
    ["__Host-XSRF-TOKEN=t; Path=/api; Secure", false], // wrong path
    ["__Host-XSRF-TOKEN=t; Path=/; Secure; Domain=craftedbyk.com", false], // Domain not allowed
    ["JSESSIONID=x; Path=/; Secure; HttpOnly", false], // unknown name
    ["tracking=1; Path=/; Secure", false],
    ["garbage", false],
  ])("%s -> %s", (cookie, expected) => {
    expect(allowedSetCookie(cookie).allowed).toBe(expected);
  });
});

describe("buildClientHeaders", () => {
  it("strips Google headers, filters Set-Cookie, adds no-store and nosniff", () => {
    const upstream = new Headers();
    upstream.append("content-type", "application/json");
    upstream.append("server", "Google Frontend");
    upstream.append("x-cloud-trace-context", "abc/1");
    upstream.append("via", "1.1 google");
    upstream.append("alt-svc", 'h3=":443"');
    upstream.append("set-cookie", "__Host-ck_session=s; Path=/; Secure; HttpOnly; SameSite=Strict");
    upstream.append("set-cookie", "JSESSIONID=x; Path=/; Secure; HttpOnly");
    upstream.append("set-cookie", "__Host-XSRF-TOKEN=t; Path=/; Secure; SameSite=Strict");

    const { headers, droppedCookies } = buildClientHeaders(upstream);
    expect(headers.get("content-type")).toBe("application/json");
    for (const h of ["server", "x-cloud-trace-context", "via", "alt-svc"]) expect(headers.has(h)).toBe(false);
    expect(headers.getSetCookie()).toEqual([
      "__Host-ck_session=s; Path=/; Secure; HttpOnly; SameSite=Strict",
      "__Host-XSRF-TOKEN=t; Path=/; Secure; SameSite=Strict",
    ]);
    expect(droppedCookies).toEqual(["JSESSIONID"]);
    expect(headers.get("cache-control")).toBe("private, no-store");
    expect(headers.get("x-content-type-options")).toBe("nosniff");
  });

  it("keeps the app's Cache-Control when no cookie is set", () => {
    const { headers } = buildClientHeaders(new Headers({ "cache-control": "public, max-age=60" }));
    expect(headers.get("cache-control")).toBe("public, max-age=60");
    expect(headers.get("x-content-type-options")).toBe("nosniff");
  });
});
