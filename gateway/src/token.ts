/**
 * Cloud Run ID token for cf-worker-invoker, minted keylessly through Workload Identity Federation
 * (PLAN.md section 4.3):
 *   self-signed JWT (GATEWAY_SIGNING_KEY) -> Google STS token exchange -> federated access token
 *   -> IAM Credentials generateIdToken(audience = CLOUD_RUN_URL) -> Google-signed ID token (1 h).
 * Cached in isolate memory (L1) and a named Cache API cache (L2), with single-flight minting.
 */
import type { Deps, Env } from "./env";
import { importSigningKey, jwtExpiry, signJwt } from "./jwt";

const STS_URL = "https://sts.googleapis.com/v1/token";
const IAM_CREDENTIALS_URL = "https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts";
const JWT_LIFETIME_SECONDS = 600; // 10 min, only needs to survive the STS exchange
const EXPIRY_MARGIN_SECONDS = 300; // treat a token as stale 5 min before it expires
export const CACHE_NAME = "craftedbyk-gateway"; // named cache: never served by the zone's CDN cache
const CACHE_KEY_BASE = "https://gateway-token-cache.invalid/id-token";

/** Mint failure. The message is for logs only and never contains Google's response body. */
export class TokenError extends Error {
  override name = "TokenError";
}

interface CachedToken {
  token: string;
  expiresAt: number; // seconds since epoch
}

let l1: CachedToken | undefined;
let inflight: Promise<string> | undefined;

/** Test hook: clear the in-memory state of this isolate. */
export function resetTokenState(): void {
  l1 = undefined;
  inflight = undefined;
}

function nowSeconds(deps: Deps): number {
  return Math.floor(deps.now() / 1000);
}

function fresh(entry: CachedToken | undefined, deps: Deps): entry is CachedToken {
  return entry !== undefined && entry.expiresAt - EXPIRY_MARGIN_SECONDS > nowSeconds(deps);
}

/** Cache key per audience and key ID, so a config change or rotation never reuses an old entry. */
async function cacheKey(env: Env): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(`${env.CLOUD_RUN_URL}|${env.INVOKER_SA_EMAIL}|${env.GATEWAY_KEY_ID}`),
  );
  const hex = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${CACHE_KEY_BASE}/${hex.slice(0, 32)}`;
}

/** The JWT aud claim: the provider's resource name with the https: prefix Google documents as the default audience. */
export function jwtAudience(wifAudience: string): string {
  return wifAudience.startsWith("//") ? `https:${wifAudience}` : wifAudience;
}

async function mint(env: Env, deps: Deps): Promise<CachedToken> {
  const now = nowSeconds(deps);
  const key = await importSigningKey(env.GATEWAY_SIGNING_KEY, env.GATEWAY_KEY_ID);
  const assertion = await signJwt(
    { iss: env.JWT_ISSUER, sub: env.JWT_SUBJECT, aud: jwtAudience(env.WIF_AUDIENCE), iat: now, exp: now + JWT_LIFETIME_SECONDS },
    key,
    env.GATEWAY_KEY_ID,
  );

  const sts = await deps.fetch(
    new Request(STS_URL, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        grantType: "urn:ietf:params:oauth:grant-type:token-exchange",
        audience: env.WIF_AUDIENCE,
        scope: "https://www.googleapis.com/auth/cloud-platform",
        requestedTokenType: "urn:ietf:params:oauth:token-type:access_token",
        subjectToken: assertion,
        subjectTokenType: "urn:ietf:params:oauth:token-type:jwt",
      }),
    }),
  );
  if (!sts.ok) {
    await sts.body?.cancel();
    throw new TokenError(`STS token exchange failed: HTTP ${sts.status}`);
  }
  const stsBody: unknown = await sts.json();
  const accessToken = stsBody && typeof stsBody === "object" && "access_token" in stsBody ? stsBody.access_token : undefined;
  if (typeof accessToken !== "string" || !accessToken) throw new TokenError("STS response has no access_token");

  const iam = await deps.fetch(
    new Request(`${IAM_CREDENTIALS_URL}/${encodeURIComponent(env.INVOKER_SA_EMAIL)}:generateIdToken`, {
      method: "POST",
      headers: { "content-type": "application/json", authorization: `Bearer ${accessToken}` },
      body: JSON.stringify({ audience: env.CLOUD_RUN_URL, includeEmail: true }),
    }),
  );
  if (!iam.ok) {
    await iam.body?.cancel();
    throw new TokenError(`generateIdToken failed: HTTP ${iam.status}`);
  }
  const iamBody: unknown = await iam.json();
  const idToken = iamBody && typeof iamBody === "object" && "token" in iamBody ? iamBody.token : undefined;
  if (typeof idToken !== "string" || !idToken) throw new TokenError("generateIdToken response has no token");

  const expiresAt = jwtExpiry(idToken) ?? now + 3600;
  return { token: idToken, expiresAt };
}

async function readL2(env: Env, deps: Deps): Promise<CachedToken | undefined> {
  try {
    const cache = await deps.openCache();
    const hit = await cache?.match(await cacheKey(env));
    if (!hit) return undefined;
    const entry: unknown = await hit.json();
    if (
      entry && typeof entry === "object" &&
      "token" in entry && typeof entry.token === "string" &&
      "expiresAt" in entry && typeof entry.expiresAt === "number"
    ) {
      return { token: entry.token, expiresAt: entry.expiresAt };
    }
  } catch {
    // The cache is an optimisation; any failure means "miss".
  }
  return undefined;
}

async function writeL2(env: Env, deps: Deps, entry: CachedToken): Promise<void> {
  const ttl = Math.min(Number(env.TOKEN_CACHE_SECONDS) || 3000, entry.expiresAt - EXPIRY_MARGIN_SECONDS - nowSeconds(deps));
  if (ttl <= 0) return;
  try {
    const cache = await deps.openCache();
    await cache?.put(
      await cacheKey(env),
      new Response(JSON.stringify(entry), {
        headers: { "content-type": "application/json", "cache-control": `max-age=${ttl}` },
      }),
    );
  } catch {
    // ignore: next isolate mints its own token
  }
}

async function deleteL2(env: Env, deps: Deps): Promise<void> {
  try {
    const cache = await deps.openCache();
    await cache?.delete(await cacheKey(env));
  } catch {
    // ignore
  }
}

/** Returns a valid ID token, minting at most once at a time per isolate. */
export async function getIdToken(env: Env, deps: Deps): Promise<string> {
  if (fresh(l1, deps)) return l1.token;
  if (inflight) return inflight;
  inflight = (async () => {
    try {
      const fromL2 = await readL2(env, deps);
      if (fresh(fromL2, deps)) {
        l1 = fromL2;
        return fromL2.token;
      }
      const minted = await mint(env, deps);
      l1 = minted;
      await writeL2(env, deps, minted);
      return minted.token;
    } finally {
      inflight = undefined;
    }
  })();
  return inflight;
}

/** Drops the cached token in this isolate and in the colo cache (after Google rejected it). */
export async function evictIdToken(env: Env, deps: Deps): Promise<void> {
  l1 = undefined;
  await deleteL2(env, deps);
}
