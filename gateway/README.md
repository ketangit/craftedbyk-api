# gateway

Cloudflare Worker `craftedbyk-api-gateway` on `craftedbyk.com/api/*`. It is the only client of the
private Cloud Run service `craftedbyk-api` (design-spec PLAN.md section 4).

Per request:
1. Only `/api/*` (anything else: 404). An `Origin` that fails `ALLOWED_ORIGIN_REGEX`: 403.
2. Gets a Cloud Run ID token for `cf-worker-invoker` **without keys**: a JWT signed with the
   gateway's own key is exchanged at Google STS (Workload Identity Federation, `cloudflare-pool`),
   then IAM Credentials `generateIdToken`. The token is cached in memory and in a named Cache API
   cache until 5 minutes before it expires, and only one mint runs at a time.
   Watermarked preview PNGs (`GET /api/puzzle/preview/<refId>.png`, no query or `?w=480|1200`) are
   kept in the named Cache API cache `craftedbyk-previews`. The Worker stores only a 200 PNG with
   `public` cache headers and no `Set-Cookie`. A hit does not call Cloud Run.
3. Forwards an allowlist of request headers and only the cookies `__Host-ck_session` and
   `__Host-XSRF-TOKEN` (on `/api/ops/*` also the operator cookies `__Host-ck_ops` and
   `__Host-ck_ops_login`); sets `X-Client-IP`, `X-Forwarded-Proto`, `X-Request-Id` and
   `X-Serverless-Authorization`. `Authorization` is never forwarded.
4. Strips Google's response headers and lets `Set-Cookie` through only for those cookies (the
   operator cookies only from `/api/ops/*`) with `__Host-` attributes (`Secure`, `Path=/`, no
   `Domain`; the session and operator cookies also `HttpOnly`).
5. If Google's front end rejects the token (401 with `WWW-Authenticate`, or a 403 HTML page),
   it evicts the token and retries once; at most one forced refresh per minute per isolate. App
   responses (JSON 403 for CSRF or Turnstile) are never retried.

Token minting failures return a generic `502`; Google's error bodies are neither returned nor logged.

## Commands

```sh
npm ci --ignore-scripts
npx tsc --noEmit     # strict typecheck of src/ (Workers types)
npm test             # Vitest in Node with fake Google endpoints, cache and clock
```

`wrangler` is pinned in `package.json` for local use (`npx wrangler tail craftedbyk-api-gateway`).
Deploys happen only through `.github/workflows/deploy-gateway.yml` (environment `production`).

## Configuration

| Name | Kind | Value |
|---|---|---|
| `ALLOWED_ORIGIN_REGEX` | var | `^https://([a-z0-9-]+\.)?craftedbyk\.com$` |
| `TOKEN_CACHE_SECONDS` | var | `3000` |
| `JWT_ISSUER` | var | `https://craftedbyk.com/gateway` |
| `JWT_SUBJECT` | var | `craftedbyk-api-gateway` |
| `GATEWAY_SIGNING_KEY` | secret | PKCS#8 RSA-2048 private key; set only by `design-spec/infra/cloudflare/rotate-signing-key.mjs` |
| `GATEWAY_KEY_ID` | secret | its `kid`; set by the same script |
| `WIF_AUDIENCE` | secret | `cloudflare-pool/gateway-provider` resource name (`//iam.googleapis.com/...`) |
| `INVOKER_SA_EMAIL` | secret | `cf-worker-invoker` email |
| `CLOUD_RUN_URL` | secret | Cloud Run service URL |

The last three are not sensitive; they are Worker secrets only to keep project identifiers out of
this public repo. How to set them: `design-spec/infra/cloudflare/README.md`.

The JWT's `aud` claim is `https:` + `WIF_AUDIENCE` (the provider's default audience); the STS
`audience` parameter is `WIF_AUDIENCE` as is.

## Route timing

The route `craftedbyk.com/api/*` only takes effect once the apex is proxied by Cloudflare
(M1.4 cutover). Until then Firebase keeps serving `/api/*`, and a deployed Worker is idle.
