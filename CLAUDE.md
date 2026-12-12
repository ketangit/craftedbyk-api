# CLAUDE.md: craftedbyk-api

This repository contains the API for `https://craftedbyk.com/api/*` and the gateway Worker. First, read the workspace `../CLAUDE.md` (security and Actions rules). Then read these sections of `../design-spec/PLAN.md`: 8 (API), 9 (CI/CD), 10 (gateway) and 15 (next work).

## Contents

- Spring Boot 4.2, Java 25, Maven. Package `com.craftedbyk.api`. Maven coordinates `com.craftedbyk:craftedbyk-api`.
- The API runs on private Cloud Run (`us-east4`, project `craftedbyk-prod`). Only the gateway Worker can call it. Clients use only `https://craftedbyk.com/api/*`.
- `gateway/` contains the Cloudflare Worker `craftedbyk-api-gateway`: TypeScript 7 (`strict`), `@cloudflare/workers-types`, Web Crypto and `fetch` only. It does not use Node.js APIs or `nodejs_compat`. Tests use Vitest.
- Data: H2 in memory, in PostgreSQL mode. Flyway migrations `V1__init.sql` (schema) and `V2__catalog.sql` (catalog). Hibernate only validates the schema.
- Checkout is a mock. A new order has the status `PENDING_PAYMENT`.

## Commands

| Task | Command |
|---|---|
| Build and all tests (CI job `verify`) | `mvn -B verify` |
| Run on the workstation (port 8080, H2) | `mvn spring-boot:run -Dspring-boot.run.profiles=local` |
| Check or fix the format (google-java-format) | `mvn spotless:check` or `mvn spotless:apply` |
| Gateway: install, type check, tests | `cd gateway && npm ci --ignore-scripts && npx tsc --noEmit && npm test` |

The `local` profile adds `http://localhost:3000` to CORS, uses the Turnstile test secret `1x0000000000000000000000000000000AA` and accepts all Turnstile hostnames.

## Security design in the code

- `security/SecurityConfig` makes the filter chain. Spring sessions are off (stateless). There is no login. All paths that are not in the endpoint list get 403.
- Filter order: security headers, CORS, CSRF, session cookie, rate limit, Turnstile. `SecurityConfig` makes the custom filters. Do not make them `@Component` beans. If you do, the servlet container registers them two times.
- CORS: the regular expression `^https://([a-z0-9-]+\.)?craftedbyk\.com$`. Credentials only for `https://craftedbyk.com`.
- CSRF: double-submit. The cookie `__Host-XSRF-TOKEN` must be equal to the header `X-XSRF-TOKEN` for each request that is not `GET`, `HEAD`, `TRACE` or `OPTIONS`.
- Sessions: cookie `__Host-ck_session` (`HttpOnly`, `Secure`, `SameSite=Strict`, `Path=/`). 256-bit random ID. The database keeps only the SHA-256 hash. The API makes a session only at the first cart write. It rotates the session when an order is made.
- Cart: on the server. The API calculates prices again when it reads the cart and when it makes the order.
- Turnstile: `POST /api/orders`. The check fails closed. The secret comes from the environment variable `TURNSTILE_SECRET_KEY`.
- Laser operator: `GET /api/ops/orders/{ref}`, `GET /api/ops/ref/{refId}`, `POST /api/ops/puzzle.svg` and `POST /api/ops/puzzle/geometry`. `ops/OpsAccess` grants them only with a valid Cloudflare Access JWT in `Cf-Access-Jwt-Assertion` (RS256 from the team JWKS, issuer, AUD tag, expiry, email claim). The values come from `APP_OPS_ACCESS_TEAM_DOMAIN` and `APP_OPS_ACCESS_AUD`. If they are empty, the endpoints are closed. Only the `local` profile can set `app.ops.allow-unauthenticated`. Shoppers cannot download cut files: `/api/puzzle/export` does not exist.
- Operator SVG (`ops/OpsSvgRenderer`): one file in mm for LightBurn. Groups: `pieces-color` (piece fills, no outline), `qr-back` (QR code of the `/ref` link, `#0000FF`, centered and mirrored left to right), `cut` (the non-overlapping laser output, black 0.1).
- Ref ID format v2 (`puzzle/ref/RefIds`): AES-256-GCM of the parameter record (`RefCode`), with a nonce from HMAC-SHA256 of the record, so the same puzzle always gets the same ID. Byte 1 is the key number: `app.refid.keys.<n>` from `REFID_KEY_<n>` (Secret Manager `refid-key:<n>`). The API encrypts with the highest number and does not start without a key. Never remove a key: the QR codes on sold puzzles need it. Only the API can read an ID. The `local` profile and the tests use a public test key.
- Customer previews: `GET /api/puzzle/preview/{refId}.png?w=480|1200` (`puzzle/preview/PreviewRenderer`, Java 2D) is the only picture that customers get. It has the craftedbyk.com watermark in the pixels (`resources/watermark`, no font at run time). `POST /api/puzzle/generate` and `GET /api/puzzle/ref/{refId}` return no piece geometry and no parameters. Only `/api/ops/*` returns geometry.
- Rate limit: one bucket for each client IP address (`X-Client-IP` from the gateway). Heavy requests (puzzle generation, `GET /api/puzzle/*`, `/api/ops/*`, orders, cart writes): 30 a minute. Other requests: 120 a minute.

## Rules that you must keep

- **SVG output:** the generator makes the same SVG as the original JavaScript generator. It uses `StrictMath`. Do not change `StrictMath` to `Math`. The tests with `src/test/resources/golden-*.svg` must pass.
- Only the `COLORED` export has colors. It has exactly one `fill="#rrggbb"` for each piece. The cut-file exports use black lines of width `0.1`. `OpsSvgRenderer` reads the piece fills from the `COLORED` output, so keep this rule.
- `CircleFractalJigsaw.assignPieceColors` and `craftedbyk-web/lib/palette.ts` must use the same palette and the same color rule.
- Do not change the original `createFrame` and `exportSvg*` methods. Panel shapes are overloads.
- Spotless must pass.
- Both stages of the `Dockerfile` use Java 25. Do not accept a Dependabot change to a different Temurin version.
- Do not add an actuator endpoint other than `health`.
- Do not add piece geometry or generator parameters to a public response. Do not draw the preview without the watermark.
- The gateway caches only `GET /api/puzzle/preview/<refId>.png` (no query or `?w=480|1200`), and only a 200 PNG with `public` cache headers and no `Set-Cookie`.
- In the gateway, keep the allowlists for request headers, cookies and `Set-Cookie`. Do not send `Authorization` to the API. The gateway sends `Cf-Access-Jwt-Assertion` only for `/api/ops/*`.

## Workflows

| Workflow | Function |
|---|---|
| `ci.yml` (job `verify`) | `mvn -B verify`, gateway type check and tests, Gitleaks |
| `deploy-api.yml` | Environment `production`. WIF login, image build and push to Artifact Registry, `gcloud run services update --image`. It changes only the image. |
| `deploy-gateway.yml` | Environment `production`. `wrangler deploy` of `gateway/`. |

You can write and change workflows. Do not run a deploy.

## Do not

- Run `gcloud`, `wrangler deploy`, `wrangler secret` or `gh secret`.
- Write real secrets, a real Turnstile secret or database credentials in a file.
- Add Neon, Stripe, `/api/checkout/**` or `/api/webhooks/stripe` before Ketan starts Milestone 2 (`PLAN.md` section 15.1).
