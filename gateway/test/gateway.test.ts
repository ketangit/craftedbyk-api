import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { MAX_BODY_BYTES, handle, isGoogleAuthRejection, resetGatewayState } from "../src/index";
import { base64UrlDecode, resetSigningKeyCache } from "../src/jwt";
import { jwtAudience, resetTokenState } from "../src/token";
import {
  CLOUD_RUN_URL,
  FakeNet,
  INVOKER,
  type TestKey,
  WIF_AUDIENCE,
  decodeJwtPart,
  generateTestKey,
  makeEnv,
} from "./harness";

let key: TestKey;
let net: FakeNet;

beforeAll(async () => {
  key = await generateTestKey();
});

beforeEach(() => {
  resetGatewayState();
  resetTokenState();
  resetSigningKeyCache();
  net = new FakeNet();
  vi.spyOn(console, "warn").mockImplementation(() => {});
  vi.spyOn(console, "error").mockImplementation(() => {});
});

function req(path: string, init: RequestInit & { headers?: Record<string, string> } = {}): Request {
  return new Request(`https://craftedbyk.com${path}`, {
    ...init,
    headers: { "cf-connecting-ip": "203.0.113.7", "cf-ray": "ray-1", ...init.headers },
  });
}

const googleForbidden = () =>
  new Response("<html><body>Error: Forbidden</body></html>", { status: 403, headers: { "content-type": "text/html; charset=UTF-8" } });
const appForbidden = () =>
  new Response(JSON.stringify({ error: "csrf" }), { status: 403, headers: { "content-type": "application/json" } });

describe("routing and origin", () => {
  it("404 outside /api/, without calling anything", async () => {
    const res = await handle(req("/"), makeEnv(key), net.deps());
    expect(res.status).toBe(404);
    expect(net.calls).toHaveLength(0);
  });

  it.each(["https://evilcraftedbyk.com", "http://craftedbyk.com", "https://a.b.craftedbyk.com"])(
    "403 for Origin %s, without minting or calling Cloud Run",
    async (origin) => {
      const res = await handle(req("/api/products", { headers: { origin } }), makeEnv(key), net.deps());
      expect(res.status).toBe(403);
      expect(await res.json()).toEqual({ error: "origin_not_allowed" });
      expect(net.calls).toHaveLength(0);
    },
  );

  it("proxies an allowed Origin and a request without Origin", async () => {
    for (const headers of [{ origin: "https://craftedbyk.com" }, {}]) {
      const res = await handle(req("/api/products", { headers }), makeEnv(key), net.deps());
      expect(res.status).toBe(200);
    }
  });
});

describe("token minting (WIF)", () => {
  it("signs a valid RS256 JWT and exchanges it at STS, then calls generateIdToken", async () => {
    await handle(req("/api/products"), makeEnv(key), net.deps());

    const [sts] = net.byUrl("https://sts.googleapis.com/");
    expect(sts).toBeDefined();
    const stsBody = JSON.parse(sts!.body) as Record<string, string>;
    expect(stsBody).toMatchObject({
      grantType: "urn:ietf:params:oauth:grant-type:token-exchange",
      audience: WIF_AUDIENCE,
      requestedTokenType: "urn:ietf:params:oauth:token-type:access_token",
      subjectTokenType: "urn:ietf:params:oauth:token-type:jwt",
      scope: "https://www.googleapis.com/auth/cloud-platform",
    });

    const [h, p, s] = stsBody.subjectToken!.split(".");
    expect(decodeJwtPart(h!)).toEqual({ alg: "RS256", typ: "JWT", kid: "gw-test-1" });
    const claims = decodeJwtPart(p!);
    const now = Math.floor(net.clock.ms / 1000);
    expect(claims).toEqual({
      iss: "https://craftedbyk.com/gateway",
      sub: "craftedbyk-api-gateway",
      aud: `https:${WIF_AUDIENCE}`,
      iat: now,
      exp: now + 600,
    });
    const valid = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5",
      key.publicKey,
      base64UrlDecode(s!),
      new TextEncoder().encode(`${h}.${p}`),
    );
    expect(valid).toBe(true);

    const [iam] = net.byUrl("https://iamcredentials.googleapis.com/");
    expect(iam!.url).toBe(
      `https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/${encodeURIComponent(INVOKER)}:generateIdToken`,
    );
    expect(iam!.headers.get("authorization")).toBe("Bearer federated-1");
    expect(JSON.parse(iam!.body)).toEqual({ audience: CLOUD_RUN_URL, includeEmail: true });
  });

  it("jwtAudience adds https: only to the // resource-name form", () => {
    expect(jwtAudience("//iam.googleapis.com/x")).toBe("https://iam.googleapis.com/x");
    expect(jwtAudience("https://iam.googleapis.com/x")).toBe("https://iam.googleapis.com/x");
  });

  it("reuses the token from memory (L1)", async () => {
    const env = makeEnv(key);
    await handle(req("/api/a"), env, net.deps());
    await handle(req("/api/b"), env, net.deps());
    expect(net.mints).toBe(1);
    expect(net.upstreamCalls).toBe(2);
  });

  it("reuses the token from the colo cache in a new isolate (L2)", async () => {
    const env = makeEnv(key);
    await handle(req("/api/a"), env, net.deps());
    resetTokenState(); // new isolate, same colo cache
    await handle(req("/api/b"), env, net.deps());
    expect(net.mints).toBe(1);
  });

  it("caches with TTL = min(TOKEN_CACHE_SECONDS, exp - 300)", async () => {
    await handle(req("/api/a"), makeEnv(key, { TOKEN_CACHE_SECONDS: "3000" }), net.deps());
    const [entry] = [...net.cache.store.values()];
    expect(new Headers(entry!.init.headers).get("cache-control")).toBe("max-age=3000");

    resetTokenState();
    net = new FakeNet();
    await handle(req("/api/a"), makeEnv(key, { TOKEN_CACHE_SECONDS: "99999" }), net.deps());
    const [entry2] = [...net.cache.store.values()];
    expect(new Headers(entry2!.init.headers).get("cache-control")).toBe("max-age=3300"); // 3600 - 300
  });

  it("mints again within 5 minutes of expiry", async () => {
    const env = makeEnv(key);
    await handle(req("/api/a"), env, net.deps());
    net.clock.ms += (3600 - 299) * 1000;
    await handle(req("/api/b"), env, net.deps());
    expect(net.mints).toBe(2);
  });

  it("single-flight: concurrent requests share one mint", async () => {
    const env = makeEnv(key);
    const results = await Promise.all(
      Array.from({ length: 5 }, (_, i) => handle(req(`/api/p${i}`), env, net.deps())),
    );
    expect(results.every((r) => r.status === 200)).toBe(true);
    expect(net.mints).toBe(1);
  });

  it.each([
    ["STS", "stsStatus"],
    ["IAM Credentials", "iamStatus"],
  ] as const)("502 without Google's error body when %s fails", async (_name, field) => {
    net[field] = 403;
    const res = await handle(req("/api/products"), makeEnv(key), net.deps());
    expect(res.status).toBe(502);
    const text = await res.text();
    expect(text).toBe(JSON.stringify({ error: "bad_gateway" }));
    expect(text).not.toContain("SECRET-GOOGLE-ERROR-DETAIL");
    expect(net.upstreamCalls).toBe(0);
    const logged = JSON.stringify((console.error as unknown as { mock: { calls: unknown[][] } }).mock.calls);
    expect(logged).not.toContain("SECRET-GOOGLE-ERROR-DETAIL");
  });

  it("502 when the signing key is not a PEM", async () => {
    const res = await handle(req("/api/products"), makeEnv(key, { GATEWAY_SIGNING_KEY: "" }), net.deps());
    expect(res.status).toBe(502);
  });
});

describe("proxying", () => {
  it("forwards path, query, method, body and only allowlisted headers", async () => {
    let seen: Request | undefined;
    net.upstream = (r) => {
      seen = r;
      return new Response("created", { status: 201 });
    };
    const res = await handle(
      req("/api/cart/items/42?x=1", {
        method: "PUT",
        body: JSON.stringify({ qty: 1 }),
        headers: {
          "content-type": "application/json",
          authorization: "Bearer evil",
          cookie: "__cf_bm=a; __Host-XSRF-TOKEN=t1",
          "x-xsrf-token": "t1",
        },
      }),
      makeEnv(key),
      net.deps(),
    );
    expect(res.status).toBe(201);
    expect(seen!.url).toBe(`${CLOUD_RUN_URL}/api/cart/items/42?x=1`);
    expect(seen!.method).toBe("PUT");
    expect(seen!.redirect).toBe("manual");
    expect(await seen!.text()).toBe(JSON.stringify({ qty: 1 }));
    expect(seen!.headers.get("authorization")).toBeNull();
    expect(seen!.headers.get("cookie")).toBe("__Host-XSRF-TOKEN=t1");
    expect(seen!.headers.get("x-client-ip")).toBe("203.0.113.7");
    expect(seen!.headers.get("x-request-id")).toBe("ray-1");
    expect(seen!.headers.get("x-serverless-authorization")).toMatch(/^Bearer /);
  });

  it("passes the operator cookies to /api/ops/* only, and their Set-Cookie back", async () => {
    const seen: Request[] = [];
    net.upstream = (r) => {
      seen.push(r);
      return new Response(null, {
        status: 302,
        headers: {
          location: "/ops",
          "set-cookie": "__Host-ck_ops=s2; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=3600",
        },
      });
    };
    const headers = { cookie: "__Host-ck_ops=s1", "cf-access-jwt-assertion": "access-jwt" };
    const ops = await handle(req("/api/ops/callback?code=c&state=s", { headers }), makeEnv(key), net.deps());
    const other = await handle(req("/api/orders/abc", { headers }), makeEnv(key), net.deps());
    expect(seen[0].headers.get("cookie")).toBe("__Host-ck_ops=s1");
    expect(seen[0].headers.get("cf-access-jwt-assertion")).toBeNull();
    expect(seen[1].headers.get("cookie")).toBeNull();
    expect(ops.status).toBe(302);
    expect(ops.headers.get("location")).toBe("/ops");
    expect(ops.headers.get("set-cookie")).toMatch(/^__Host-ck_ops=s2;/);
    expect(ops.headers.get("cache-control")).toBe("private, no-store");
    expect(other.headers.get("set-cookie")).toBeNull();
  });

  it("passes redirects through instead of following them", async () => {
    net.upstream = () => new Response(null, { status: 302, headers: { location: "https://elsewhere.example/" } });
    const res = await handle(req("/api/x"), makeEnv(key), net.deps());
    expect(res.status).toBe(302);
    expect(res.headers.get("location")).toBe("https://elsewhere.example/");
  });

  it("filters the response: Google headers stripped, foreign Set-Cookie dropped and logged by name", async () => {
    net.upstream = () => {
      const h = new Headers({ "content-type": "application/json", server: "Google Frontend" });
      h.append("set-cookie", "__Host-ck_session=s; Path=/; Secure; HttpOnly; SameSite=Strict");
      h.append("set-cookie", "tracker=secret-value; Path=/; Secure");
      return new Response("{}", { status: 200, headers: h });
    };
    const res = await handle(req("/api/cart"), makeEnv(key), net.deps());
    expect(res.headers.has("server")).toBe(false);
    expect(res.headers.getSetCookie()).toEqual(["__Host-ck_session=s; Path=/; Secure; HttpOnly; SameSite=Strict"]);
    expect(res.headers.get("cache-control")).toBe("private, no-store");
    const warned = JSON.stringify((console.warn as unknown as { mock: { calls: unknown[][] } }).mock.calls);
    expect(warned).toContain("tracker");
    expect(warned).not.toContain("secret-value");
  });

  it("413 for a body over the limit, without minting", async () => {
    const big = new Uint8Array(MAX_BODY_BYTES + 1);
    const res = await handle(req("/api/orders", { method: "POST", body: big }), makeEnv(key), net.deps());
    expect(res.status).toBe(413);
    expect(net.mints).toBe(0);
  });
});

describe("retry after Google rejects the token", () => {
  it("isGoogleAuthRejection distinguishes Google from the app", () => {
    expect(isGoogleAuthRejection(googleForbidden())).toBe(true);
    expect(isGoogleAuthRejection(new Response(null, { status: 401, headers: { "www-authenticate": "Bearer" } }))).toBe(true);
    expect(isGoogleAuthRejection(appForbidden())).toBe(false);
    expect(isGoogleAuthRejection(new Response(null, { status: 401 }))).toBe(false);
    expect(isGoogleAuthRejection(new Response("<html>", { status: 500, headers: { "content-type": "text/html" } }))).toBe(false);
  });

  it("evicts, re-mints and retries once with the same body", async () => {
    const bodies: string[] = [];
    const tokens: string[] = [];
    net.upstream = async (r, call) => {
      bodies.push(await r.text());
      tokens.push(r.headers.get("x-serverless-authorization") ?? "");
      return call === 1 ? googleForbidden() : new Response("ok", { status: 200 });
    };
    const res = await handle(
      req("/api/orders", { method: "POST", body: '{"a":1}', headers: { "content-type": "application/json" } }),
      makeEnv(key),
      net.deps(),
    );
    expect(res.status).toBe(200);
    expect(net.upstreamCalls).toBe(2);
    expect(net.mints).toBe(2);
    expect(bodies).toEqual(['{"a":1}', '{"a":1}']);
    expect(tokens[0]).not.toBe(tokens[1]);
  });

  it("does not retry or re-mint on an app 403 (CSRF, Turnstile)", async () => {
    net.upstream = () => appForbidden();
    const res = await handle(req("/api/orders", { method: "POST", body: "{}" }), makeEnv(key), net.deps());
    expect(res.status).toBe(403);
    expect(net.upstreamCalls).toBe(1);
    expect(net.mints).toBe(1);
  });

  it("forces at most one refresh per minute per isolate", async () => {
    net.upstream = () => googleForbidden();
    const env = makeEnv(key);
    await handle(req("/api/a"), env, net.deps());
    expect(net.mints).toBe(2); // initial + one forced refresh
    await handle(req("/api/b"), env, net.deps());
    expect(net.mints).toBe(2); // within the minute: no new forced refresh
    expect(net.upstreamCalls).toBe(3);
    net.clock.ms += 60_000;
    await handle(req("/api/c"), env, net.deps());
    expect(net.mints).toBe(3);
  });
});

describe("preview edge cache", () => {
  const png = (headers: Record<string, string> = {}) =>
    new Response("PNG-BYTES", {
      status: 200,
      headers: { "content-type": "image/png", "cache-control": "max-age=31536000, public, immutable", ...headers },
    });
  const path = "/api/puzzle/preview/AgEabcdefghijklmnopqrstuvwxyz0123456789-_ABCDEFGH.png";

  it("a miss calls Cloud Run and stores; a hit does not call Cloud Run", async () => {
    net.upstream = () => png();
    const first = await handle(req(`${path}?w=480`), makeEnv(key), net.deps());
    expect(first.status).toBe(200);
    expect(await first.text()).toBe("PNG-BYTES");
    expect(net.upstreamCalls).toBe(1);
    expect([...net.previewCache.store.keys()]).toEqual([`https://craftedbyk.com${path}?w=480`]);

    const second = await handle(req(`${path}?w=480`), makeEnv(key), net.deps());
    expect(await second.text()).toBe("PNG-BYTES");
    expect(net.upstreamCalls).toBe(1);
  });

  it("no query and w=1200 share one entry", async () => {
    net.upstream = () => png();
    await handle(req(path), makeEnv(key), net.deps());
    await handle(req(`${path}?w=1200`), makeEnv(key), net.deps());
    expect(net.upstreamCalls).toBe(1);
  });

  it("does not store errors, cookies or other content", async () => {
    for (const res of [
      () => new Response(JSON.stringify({ error: "invalid_ref" }), { status: 400, headers: { "content-type": "application/json" } }),
      () => png({ "set-cookie": "__Host-ck_session=x; Path=/; Secure; HttpOnly" }),
      () => png({ "cache-control": "private, no-store" }),
    ]) {
      net.upstream = res;
      await handle(req(path), makeEnv(key), net.deps());
    }
    expect(net.previewCache.store.size).toBe(0);
  });

  it("other widths, extra query keys and other methods bypass the cache", async () => {
    net.upstream = () => png();
    for (const p of [`${path}?w=2000`, `${path}?w=480&x=1`, `${path}?w=480&w=1200`]) {
      await handle(req(p), makeEnv(key), net.deps());
    }
    await handle(req("/api/puzzle/generate", { method: "POST", body: "{}" }), makeEnv(key), net.deps());
    expect(net.previewCache.store.size).toBe(0);
    expect(net.upstreamCalls).toBe(4);
  });
});
