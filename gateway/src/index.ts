/**
 * craftedbyk-api gateway: craftedbyk.com/api/* -> craftedbyk-api on private Cloud Run.
 * PLAN.md section 4. Web Crypto and fetch only; no Node APIs.
 */
import type { Deps, Env } from "./env";
import { buildClientHeaders, buildUpstreamHeaders, originAllowed } from "./headers";
import { CACHE_NAME, TokenError, evictIdToken, getIdToken } from "./token";

export const MAX_BODY_BYTES = 1024 * 1024; // request bodies are buffered so a retry can resend them
export const PREVIEW_CACHE_NAME = "craftedbyk-previews";
const PREVIEW_PATH = /^\/api\/puzzle\/preview\/[A-Za-z0-9_-]{1,200}\.png$/;
const PREVIEW_WIDTHS = new Set(["480", "1200"]);
const FORCED_REFRESH_INTERVAL_MS = 60_000; // at most one forced token refresh per minute per isolate

let lastForcedRefresh = -Infinity;
let originRegex: { source: string; re: RegExp } | undefined;

/** Test hook: clear per-isolate state. */
export function resetGatewayState(): void {
  lastForcedRefresh = -Infinity;
  originRegex = undefined;
}

function json(status: number, error: string): Response {
  return new Response(JSON.stringify({ error }), {
    status,
    headers: {
      "content-type": "application/json",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
    },
  });
}

function allowedOrigins(env: Env): RegExp {
  if (!originRegex || originRegex.source !== env.ALLOWED_ORIGIN_REGEX) {
    originRegex = { source: env.ALLOWED_ORIGIN_REGEX, re: new RegExp(env.ALLOWED_ORIGIN_REGEX) };
  }
  return originRegex.re;
}

/**
 * True when a 401/403 came from Google's front end (token rejected), not from the app.
 * Google: 401 with WWW-Authenticate, or 403 with an HTML body. The app answers in JSON
 * (CSRF, Turnstile), and those must not trigger a token refresh.
 */
export function isGoogleAuthRejection(res: Response): boolean {
  if (res.status === 401) return res.headers.has("www-authenticate");
  if (res.status === 403) return (res.headers.get("content-type") ?? "").toLowerCase().startsWith("text/html");
  return false;
}

async function readBody(request: Request): Promise<ArrayBuffer | null | "too-large"> {
  if (request.method === "GET" || request.method === "HEAD" || request.body === null) return null;
  const declared = Number(request.headers.get("content-length") ?? "0");
  if (declared > MAX_BODY_BYTES) return "too-large";
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_BODY_BYTES) {
      await reader.cancel();
      return "too-large";
    }
    chunks.push(value);
  }
  const body = new Uint8Array(total);
  let offset = 0;
  for (const c of chunks) {
    body.set(c, offset);
    offset += c.byteLength;
  }
  return body.buffer;
}

/**
 * The edge-cache key of a preview request, or null if the request is not a cacheable preview.
 * Only `GET /api/puzzle/preview/<refId>.png` with no query or `?w=480|1200` qualifies, so a client
 * cannot fill the cache with variants. The API answers the same bytes for the same key.
 */
export function previewCacheKey(request: Request, url: URL): string | null {
  if (request.method !== "GET" || !PREVIEW_PATH.test(url.pathname)) return null;
  const keys = [...url.searchParams.keys()];
  const w = url.searchParams.get("w") ?? "1200";
  if (keys.some((k) => k !== "w") || url.searchParams.getAll("w").length > 1 || !PREVIEW_WIDTHS.has(w)) {
    return null;
  }
  return `${url.origin}${url.pathname}?w=${w}`;
}

export async function handle(request: Request, env: Env, deps: Deps): Promise<Response> {
  const url = new URL(request.url);
  if (!url.pathname.startsWith("/api/")) return json(404, "not_found");

  if (!originAllowed(request.headers.get("origin"), allowedOrigins(env))) return json(403, "origin_not_allowed");

  const cacheKey = previewCacheKey(request, url);
  const previews = cacheKey ? await deps.openPreviewCache() : undefined;
  if (cacheKey && previews) {
    const hit = await previews.match(cacheKey);
    if (hit) return hit;
  }
  const res = await proxy(request, url, env, deps);
  // Store only a clean success: a PNG, no cookie, publicly cacheable.
  if (
    cacheKey &&
    previews &&
    res.status === 200 &&
    !res.headers.has("set-cookie") &&
    (res.headers.get("content-type") ?? "").startsWith("image/png") &&
    (res.headers.get("cache-control") ?? "").includes("public")
  ) {
    await previews.put(cacheKey, res.clone());
  }
  return res;
}

async function proxy(request: Request, url: URL, env: Env, deps: Deps): Promise<Response> {

  const body = await readBody(request);
  if (body === "too-large") return json(413, "payload_too_large");

  const upstreamUrl = new URL(url.pathname + url.search, env.CLOUD_RUN_URL);
  const send = async (idToken: string): Promise<Response> =>
    deps.fetch(
      new Request(upstreamUrl, {
        method: request.method,
        headers: buildUpstreamHeaders(request.headers, idToken, url.pathname),
        body,
        redirect: "manual",
      }),
    );

  let upstream: Response;
  try {
    upstream = await send(await getIdToken(env, deps));
    if (isGoogleAuthRejection(upstream) && deps.now() - lastForcedRefresh >= FORCED_REFRESH_INTERVAL_MS) {
      lastForcedRefresh = deps.now();
      await upstream.body?.cancel();
      await evictIdToken(env, deps);
      console.warn(JSON.stringify({ event: "token_rejected_retry", status: upstream.status }));
      upstream = await send(await getIdToken(env, deps));
    }
  } catch (err) {
    const reason = err instanceof TokenError ? err.message : "upstream fetch failed";
    console.error(JSON.stringify({ event: "gateway_error", reason, ray: request.headers.get("cf-ray") }));
    return json(502, "bad_gateway");
  }

  const { headers, droppedCookies } = buildClientHeaders(upstream.headers, url.pathname);
  if (droppedCookies.length > 0) {
    console.warn(JSON.stringify({ event: "set_cookie_dropped", names: droppedCookies, path: url.pathname }));
  }
  // Body is streamed through unchanged.
  return new Response(upstream.body, { status: upstream.status, statusText: upstream.statusText, headers });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    return handle(request, env, {
      fetch: (r) => fetch(r),
      openCache: () => caches.open(CACHE_NAME),
      openPreviewCache: () => caches.open(PREVIEW_CACHE_NAME),
      now: () => Date.now(),
    });
  },
} satisfies ExportedHandler<Env>;
