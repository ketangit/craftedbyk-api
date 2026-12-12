/** Worker bindings. Vars come from wrangler.toml; the rest are Worker secrets (PLAN.md section 4.2). */
export interface Env {
  // vars (non-secret, committed)
  ALLOWED_ORIGIN_REGEX: string;
  TOKEN_CACHE_SECONDS: string;
  JWT_ISSUER: string;
  JWT_SUBJECT: string;
  // secrets (set with `wrangler secret put`, never in a file)
  GATEWAY_SIGNING_KEY: string; // PKCS#8 PEM, RSA-2048
  GATEWAY_KEY_ID: string; // kid of the matching public key in gateway-jwks.json
  WIF_AUDIENCE: string; // //iam.googleapis.com/projects/<n>/locations/global/workloadIdentityPools/cloudflare-pool/providers/gateway-provider
  INVOKER_SA_EMAIL: string; // cf-worker-invoker@<project>.iam.gserviceaccount.com
  CLOUD_RUN_URL: string; // https://<service>.run.app (ID token audience and upstream base URL)
}

/** Seams for tests: production uses the Workers globals. */
export interface Deps {
  fetch: (request: Request) => Promise<Response>;
  openCache: () => Promise<Cache | undefined>;
  openPreviewCache: () => Promise<Cache | undefined>; // watermarked preview PNGs (edge cache)
  now: () => number; // milliseconds since epoch
}
