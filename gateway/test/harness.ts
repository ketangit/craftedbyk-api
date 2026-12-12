/** Test harness: a throwaway RSA key, fake Google endpoints, fake Cloud Run, fake cache and clock. */
import type { Deps, Env } from "../src/env";
import { base64UrlEncode } from "../src/jwt";

export const CLOUD_RUN_URL = "https://craftedbyk-api-test-uk.a.run.app";
export const WIF_AUDIENCE =
  "//iam.googleapis.com/projects/123/locations/global/workloadIdentityPools/cloudflare-pool/providers/gateway-provider";
export const INVOKER = "cf-worker-invoker@example-project.iam.gserviceaccount.com";

export interface TestKey {
  pem: string;
  publicKey: CryptoKey;
}

/** Generates an in-memory RSA-2048 key pair for the test run (never written anywhere). */
export async function generateTestKey(): Promise<TestKey> {
  const alg = { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" };
  const pair = (await crypto.subtle.generateKey(alg, true, ["sign", "verify"])) as CryptoKeyPair;
  const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  const b64 = btoa(String.fromCharCode(...der));
  const pem = `-----BEGIN PRIVATE KEY-----\n${b64.match(/.{1,64}/g)!.join("\n")}\n-----END PRIVATE KEY-----\n`;
  return { pem, publicKey: pair.publicKey };
}

export function makeEnv(key: TestKey, overrides: Partial<Env> = {}): Env {
  return {
    ALLOWED_ORIGIN_REGEX: "^https://([a-z0-9-]+\\.)?craftedbyk\\.com$",
    TOKEN_CACHE_SECONDS: "3000",
    JWT_ISSUER: "https://craftedbyk.com/gateway",
    JWT_SUBJECT: "craftedbyk-api-gateway",
    GATEWAY_SIGNING_KEY: key.pem,
    GATEWAY_KEY_ID: "gw-test-1",
    WIF_AUDIENCE,
    INVOKER_SA_EMAIL: INVOKER,
    CLOUD_RUN_URL,
    ...overrides,
  };
}

/** An unsigned JWT-shaped token with the given exp (Google's ID token stand-in). */
export function fakeIdToken(n: number, exp: number): string {
  const enc = (o: object) => base64UrlEncode(new TextEncoder().encode(JSON.stringify(o)));
  return `${enc({ alg: "RS256" })}.${enc({ exp, n })}.sig`;
}

export class FakeCache {
  store = new Map<string, { body: string; init: ResponseInit }>();
  async match(key: string): Promise<Response | undefined> {
    const hit = this.store.get(key);
    return hit ? new Response(hit.body, hit.init) : undefined;
  }
  async put(key: string, res: Response): Promise<void> {
    this.store.set(key, { body: await res.text(), init: { headers: res.headers } });
  }
  async delete(key: string): Promise<boolean> {
    return this.store.delete(key);
  }
}

export interface Recorded {
  url: string;
  method: string;
  headers: Headers;
  body: string;
}

export type UpstreamHandler = (req: Request, call: number) => Response | Promise<Response>;

/**
 * Fake network: Google STS, IAM Credentials and Cloud Run. Counts mints and records every request.
 * `stsStatus` / `iamStatus` make those endpoints fail.
 */
export class FakeNet {
  calls: Recorded[] = [];
  mints = 0;
  upstreamCalls = 0;
  stsStatus = 200;
  iamStatus = 200;
  clock = { ms: Date.UTC(2026, 11, 6, 12, 0, 0) };
  cache = new FakeCache();
  previewCache = new FakeCache();
  upstream: UpstreamHandler = () =>
    new Response(JSON.stringify({ ok: true }), { status: 200, headers: { "content-type": "application/json" } });

  deps(): Deps {
    return {
      fetch: (r) => this.fetch(r),
      openCache: async () => this.cache as unknown as Cache,
      openPreviewCache: async () => this.previewCache as unknown as Cache,
      now: () => this.clock.ms,
    };
  }

  private async fetch(req: Request): Promise<Response> {
    const body = req.body ? await req.clone().text() : "";
    this.calls.push({ url: req.url, method: req.method, headers: new Headers(req.headers), body });
    const nowSec = Math.floor(this.clock.ms / 1000);

    if (req.url === "https://sts.googleapis.com/v1/token") {
      if (this.stsStatus !== 200) {
        return new Response("SECRET-GOOGLE-ERROR-DETAIL", { status: this.stsStatus });
      }
      return Response.json({ access_token: `federated-${this.mints + 1}`, token_type: "Bearer", expires_in: 3600 });
    }
    if (req.url.startsWith("https://iamcredentials.googleapis.com/")) {
      if (this.iamStatus !== 200) {
        return new Response("SECRET-GOOGLE-ERROR-DETAIL", { status: this.iamStatus });
      }
      this.mints++;
      return Response.json({ token: fakeIdToken(this.mints, nowSec + 3600) });
    }
    if (req.url.startsWith(CLOUD_RUN_URL)) {
      this.upstreamCalls++;
      return this.upstream(req, this.upstreamCalls);
    }
    throw new Error(`unexpected fetch ${req.url}`);
  }

  byUrl(prefix: string): Recorded[] {
    return this.calls.filter((c) => c.url.startsWith(prefix));
  }
}

export function decodeJwtPart(part: string): Record<string, unknown> {
  const b64 = part.replace(/-/g, "+").replace(/_/g, "/");
  return JSON.parse(atob(b64 + "===".slice((b64.length + 3) % 4))) as Record<string, unknown>;
}
