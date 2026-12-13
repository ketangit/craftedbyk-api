# CLAUDE.md: craftedbyk-api

This repository contains the API for `https://craftedbyk.com/api/*` and the gateway Worker. First, read the workspace `../CLAUDE.md` (security and Actions rules). Then read these sections of `../design-spec/PLAN.md`: 8 (API), 9 (CI/CD), 10 (gateway) and 15 (next work).

## Contents

- Spring Boot 4.2, Java 25, Maven. Package `com.craftedbyk.api`. Maven coordinates `com.craftedbyk:craftedbyk-api`.
- The API runs on private Cloud Run (`us-east4`, project `craftedbyk-prod`). Only the gateway Worker can call it. Clients use only `https://craftedbyk.com/api/*`.
- `gateway/` contains the Cloudflare Worker `craftedbyk-api-gateway`: TypeScript 7 (`strict`), `@cloudflare/workers-types`, Web Crypto and `fetch` only. It does not use Node.js APIs or `nodejs_compat`. Tests use Vitest.
- Data: H2 in memory, in PostgreSQL mode. Flyway migrations `V1__init.sql` (schema), `V2__catalog.sql` (catalog), `V3__plywood_presets.sql` (plywood materials, catalog on presets, `order_items.units_per_item`), `V4__preset_tiles_5mm_border.sql` (catalog on the 5 mm border presets) and `V5__product_presets.sql` (each product names its preset and difficulty; the Twin Coasters product). Hibernate only validates the schema.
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
- Catalog units: each unit of a catalog product is its own cart line (quantity 1) with a random seed (`SecureRandom`, 0 to 4294967295), its own ref ID and its own order spec. The product seed is only the showcase seed for `/shop` and `/product`. `Product.toSpec()` makes the spec from the product preset. A `PATCH` to more than 1 on a catalog line gets `400 quantity_fixed`.
- Turnstile: `POST /api/orders`. The check fails closed. The secret comes from the environment variable `TURNSTILE_SECRET_KEY`.
- Laser operator: `GET /api/ops/orders/{ref}`, `GET /api/ops/ref/{refId}`, `GET /api/ops/me`, `POST /api/ops/puzzle.svg`, `POST /api/ops/puzzle/geometry` and `POST /api/ops/logout`. `ops/OpsAccess` grants them only with a valid operator session cookie `__Host-ck_ops`; without one they answer `401 {"error":"ops_sign_in"}`. Shoppers cannot download cut files: `/api/puzzle/export` does not exist.
- Operator sign-in (`ops/OpsLoginController`, PLAN.md 15.5): `GET /api/ops/login` and `GET /api/ops/callback`, Google OpenID Connect with PKCE. `ops/OpsGoogle` checks the ID token (signature, issuer, audience, nonce, `email_verified`, `hd` = `craftedbyk.com`); the email must be in `APP_OPS_ALLOWED_EMAILS`. `ops/OpsSession` signs the session cookie (HMAC-SHA256, fixed life `app.ops.session-ttl` = 1 hour, activity does not extend it) and encrypts the 10-minute login cookie `__Host-ck_ops_login` (AES-GCM). Values: `APP_OPS_GOOGLE_CLIENT_ID`, `APP_OPS_GOOGLE_CLIENT_SECRET`, `APP_OPS_SESSION_KEY`, `APP_OPS_ALLOWED_EMAILS`. If one is missing, the endpoints are closed and `/api/ops/login` answers 503. Only the `local` profile can set `app.ops.allow-unauthenticated`. The tests use public test values (`src/test/resources/config/application.yml`) and a fake Google token exchange.
- Operator SVG (`ops/OpsSvgRenderer`): one file in mm for LightBurn, two parts side by side, 4 mm apart, nothing mirrored. Bottom part (left): `bottom-cut` (the panel outline, black 0.1) and `bottom-engrave` (`#0000FF`, filled: the QR code of the `/r/<ref ID>` link 48 mm, always version 4 with error correction Q (`QR_VERSION`, `QR_ECC`), the K mark 42 mm high, the text `craftedbyk.com` from `src/main/resources/craftedbyk.svg` at its own size, about 85 × 11 mm, even-odd fill; centered, equal 10 mm gaps, the group centered top to bottom; smaller on a small part, QR code at least 25 mm; no QR code for a puzzle without a ref ID). Top part (right, `top-part`): `pieces-color` (piece fills, no outline) and `cut` (the non-overlapping laser output, black 0.1). Test file: `src/test/resources/golden-ops-laser-square-medium.svg`. A test reads the engraved QR code back with ZXing (`com.google.zxing:core`, test scope only).
- Ref ID format 1 (`puzzle/ref/RefIds`, PLAN.md 8.16): an 8-byte record (format 1, catalog revision, entry number (preset and difficulty), material number, seed (unsigned 32-bit)) sealed with AES-256 Key Wrap with Padding (`AES/KWP/NoPadding`, RFC 5649): 16 bytes with a 64-bit integrity check. Base32 upper case, 26 characters. Do not use ECB or a hand-made block construction (CodeQL rejects it). The link is `HTTPS://CRAFTEDBYK.COM/R/<ID>` (51 characters, QR alphanumeric mode, version 4-Q). The same puzzle always gets the same ID; a changed ID fails the integrity check. No database. Only presets have an ID: raw parameters on `/api/ops/*` get `refId` null. Seeds are whole numbers from 0 to 4294967295 (`400 invalid_seed` for others).
- Ref catalog (`puzzle/ref/RefCatalog`): the frozen tables that turn an ID back into the generator input. A revision covers the preset table, the palette and the color rule. Never change a revision. When `PuzzlePreset`, the palette or the color rule changes, add the next revision and make it `CURRENT`; `RefCatalogTest` fails until you do. Material numbers never change (0 `BIRCH_PLY`, 1 `BIRCH_PLY_COLORED`).
- Ref ID keys: `app.refid.keys.<n>` from `REFID_KEY_<n>` (Secret Manager `refid-key:<n>`). The ID has no key number: the API makes IDs with the highest number and tries each key to read one. It does not start without a key. Never remove a key: the QR codes on sold puzzles need it. The `local` profile and the tests use a public test key.
- Presets (`puzzle/preset`, PLAN.md 8.19): the public endpoints `POST /api/puzzle/generate` and `PUT /api/cart/items` (custom item `customPuzzle`) accept only `{shape, size, difficulty, seed, nonDeterministic}` (`CustomPuzzleRequest`). `PuzzlePreset` makes the generator input. Raw generator parameters (`PuzzleRequest`) are accepted only on `/api/ops/*`. Prices are fixed for each preset, difficulty and material (`PricingService`). Materials: `BIRCH_PLY` (natural pieces) and `BIRCH_PLY_COLORED`. An order item keeps the resolved spec, so a later change to the preset table does not change an ordered puzzle.
- Piece counts: use `GeneratedPuzzle.pieceCount()`, not `jigsaw().npieces()`. On a round panel it counts the pieces after the trim to the disc.
- Coaster edge (`CircleFractalJigsaw`, round panel with a ring): the disc edge cuts the pieces into closed parts (`Loop`). Where a part has a neck thinner than `NECK_MM` (1 mm) at the disc edge, a short straight cut divides it. A part on the disc edge with less area than one tile (`sliverAreaMm2`) joins the frame ring: it is not cut, drawn or counted. The laser file cuts the edges of the kept pieces and the outer circle; the inner edge of the ring is cut only where a kept piece touches it. The coaster preset uses 8 mm tiles (radius 4), a 5 mm ring and a 14 x 14 grid.
- Customer previews: `GET /api/puzzle/preview/{refId}.png?w=480|1200` (`puzzle/preview/PreviewRenderer`, Java 2D) is the only picture that customers get. It has the craftedbyk.com watermark in the pixels (`resources/watermark`, no font at run time). `POST /api/puzzle/generate`, `GET /api/puzzle/ref/{refId}` and `GET /api/products` (`ProductView`: size, piece count and the preview `refId`) return no piece geometry and no parameters. Only `/api/ops/*` returns geometry.
- Rate limit: one bucket for each client IP address (`X-Client-IP` from the gateway). Heavy requests (puzzle generation, `GET /api/puzzle/*`, `/api/ops/*`, orders, cart writes): 30 a minute. Other requests: 120 a minute.

## Rules that you must keep

- Do not accept raw generator parameters on a public endpoint. Customers can order only presets.
- If you change the preset table, measure the piece counts again (200 seeds) and update `PuzzlePresetTest` and PLAN.md 8.19. Add a new revision in `RefCatalog`; do not change an existing one.
- **SVG output:** the generator makes the same SVG as the original JavaScript generator. It uses `StrictMath`. Do not change `StrictMath` to `Math`. The tests with `src/test/resources/golden-*.svg` must pass.
- Only the `COLORED` export has colors. It has exactly one `fill="#rrggbb"` for each piece. The cut-file exports use black lines of width `0.1`. `OpsSvgRenderer` reads the piece fills from the `COLORED` output, so keep this rule.
- The palette (`BARK_BROWN`, `ACRYLIC_PIECE_COLORS`) and the color rule (`assignPieceColors`) exist only in `CircleFractalJigsaw`. Do not copy them. The colored export, the preview PNG, the operator SVG and `POST /api/ops/puzzle/geometry` (`pieceColors`, `frameColor`) all use them. The website has no palette. A change to the palette, its order or the color rule needs a new `RefCatalog` revision, and the earlier palette and rule must stay for the earlier revision.
- The palette stands for real acrylic paints. The paint list (brand, color name and code; Bark Brown for the outer edge, 15 colors for the pieces) is in [`docs/COLORS.md`](docs/COLORS.md). If you change a palette color, check it against that list.
- Do not change the original `createFrame` and `exportSvg*` methods. Panel shapes are overloads.
- Spotless must pass.
- Both stages of the `Dockerfile` use Java 25. Do not accept a Dependabot change to a different Temurin version.
- Do not add an actuator endpoint other than `health`.
- Do not add piece geometry or generator parameters to a public response. Do not draw the preview without the watermark.
- The gateway caches only `GET /api/puzzle/preview/<refId>.png` (no query or `?w=480|1200`), and only a 200 PNG with `public` cache headers and no `Set-Cookie`.
- In the gateway, keep the allowlists for request headers, cookies and `Set-Cookie`. Do not send `Authorization` to the API. The operator cookies go upstream, and come back in `Set-Cookie`, only on `/api/ops/*`.
- Never log an ID token, an authorization code or a cookie value. Log only the reason.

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
