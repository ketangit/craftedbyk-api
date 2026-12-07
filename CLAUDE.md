# CLAUDE.md: craftedbyk-api

Backend for `https://craftedbyk.com/api/*`. Read the workspace `../CLAUDE.md` (security and Actions rules) and `../design-spec/PLAN.md` first. Relevant sections: **§3.2** (layout, port table, API surface), **§4** (gateway), **§5** (security), **§5.6** (sessions), **§10a M1.2/M1.3** (Milestone 1 scope).

## What this repo is

- Spring Boot **4.2**, **Java 25**, Maven. Ported from `../fractal-forge/backend` (read-only source).
- Package `com.craftedbyk.api`; Maven `com.craftedbyk:craftedbyk-api`.
- Runs on **private Cloud Run** (`us-east4`, `craftedbyk-prod`). Only the gateway Worker can call it. Clients reach it only via `https://craftedbyk.com/api/*`.
- `gateway/`: the Cloudflare Worker (**TypeScript 7+**, `strict`, `@cloudflare/workers-types`, Web Crypto only, no Node polyfills, no `nodejs_compat`) that fronts the API (PLAN.md §4). Tests with Vitest (the Workers pool if needed).

## Commands

| Task | Command |
|---|---|
| Build + all tests (CI job `verify`) | `mvn -B verify` |
| Run locally (port 8080, H2) | `mvn spring-boot:run -Dspring-boot.run.profiles=local` |
| Format check / fix | `mvn spotless:check` / `mvn spotless:apply` |
| Gateway typecheck / tests | `cd gateway && npm ci --ignore-scripts && npx tsc --noEmit && npm test` |

The `local` profile: allows `http://localhost:3000` in CORS, uses the Turnstile **test** secret `1x0000000000000000000000000000000AA`, H2 in-memory.

## Milestone 1 scope (PLAN.md §10a M1.2)

- Port the backend: rename `com.fractalforge.puzzle` → `com.craftedbyk.api`. **Delete `WebConfig`** (static files and hard-coded CORS).
- `security/`: `SecurityConfig` (stateless Spring, deny-by-default), `RegexCorsConfiguration` (exact regex `^https://([a-z0-9-]+\.)?craftedbyk\.com$`; **credentials only for `https://craftedbyk.com`**), CSRF double-submit (`__Host-XSRF-TOKEN` / `X-XSRF-TOKEN`), `ClientIpResolver` (`X-Client-IP` from the Worker), `TurnstileFilter` (`POST /api/orders`, `POST /api/puzzle/export`; fails closed), `RateLimitFilter` keyed on the client IP. Custom filters are constructed in config, **not** `@Component`.
- `session/` + `cart/`: `__Host-ck_session` (`HttpOnly; Secure; SameSite=Strict; Path=/`), 256-bit random ID stored as SHA-256, lazy creation, rotation on order, `Cache-Control: private, no-store`. Server cart; prices always recomputed server-side.
- Data: **Flyway** from day one; `V1__init.sql` runs on **H2 in PostgreSQL mode** (`jdbc:h2:mem:craftedbyk;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1`), `ddl-auto=validate`. Postgres-only grants go in a separate Postgres-only migration location.
- Keep the mock checkout (`PENDING_PAYMENT`). **Not in M1:** Stripe, `/api/checkout/**`, `/api/webhooks/stripe`, Neon/Postgres.
- Backend-only `Dockerfile` (multi-stage, non-root uid 1001), `.dockerignore`/`.gcloudignore` excluding `gateway/`, `.github/`, `target/`.
- Workflows: `ci.yml` (job **`verify`**: `mvn -B verify` + gateway typecheck), `deploy-api.yml` (environment `production`, WIF → Artifact Registry → `gcloud run services update --image` only), `deploy-gateway.yml` (`paths: gateway/**`, `cloudflare/wrangler-action`). Write deploy workflows; never run them.

## Tests that must exist (PLAN.md §11 P2)

CORS (allowed, denied, `http://`, `evilcraftedbyk.com`, `a.b.craftedbyk.com`, credentials only for the apex) · CSRF (missing or mismatched → 403; webhook path exempt) · Turnstile (missing/invalid/valid; OPTIONS skipped; fails closed on timeout) · rate limiter keyed on `X-Client-IP` · sessions (lazy creation, `__Host-` attributes, hash at rest, rotation on order, expiry, unknown cookie cleared) · no `Set-Cookie` except the two allowed names.

## Do not break (carried over from fractal-forge)

- **SVG golden-file parity:** the generator reproduces the original JS byte-for-byte using `StrictMath.sin`. `src/test/resources/golden-*.svg` must stay green. Never swap `StrictMath` for `Math`.
- Only the `COLORED` export is colourised; cut-file exports keep black `0.1` hairlines. `COLORED` emits exactly one `fill="#rrggbb"` per piece.
- `CircleFractalJigsaw.assignPieceColors` must stay in sync with `craftedbyk-web/lib/palette.ts` (same palette, same greedy rule).
- Original `createFrame`/`exportSvg*` methods stay byte-for-byte; panel shapes are overloads.
- Spotless (google-java-format) must pass.

## Never

Run `gcloud`, `wrangler deploy`/`secret`, or `gh secret`. Commit real secrets, a real Turnstile secret, or DB credentials. Expose actuator endpoints other than `health`. Forward `Authorization`/`Cookie` blindly in the gateway (allowlists in PLAN.md §4.4).
