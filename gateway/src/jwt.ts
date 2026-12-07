/** RS256 JWTs with Web Crypto only (no Node APIs). PLAN.md section 4.3. */

const ALG = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" } as const;

export function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function base64UrlDecode(text: string): Uint8Array {
  const b64 = text.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((text.length + 3) % 4);
  const binary = atob(b64);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
  return out;
}

function utf8(text: string): Uint8Array {
  return new TextEncoder().encode(text);
}

// Matches both PKCS#8 PEM armour lines (BEGIN and END) without spelling out a full key block.
const PEM_ARMOUR = /-----(?:BEGIN|END) PRIVATE KEY-----/g;

/** Decodes a PKCS#8 PEM private key to DER bytes. */
export function pemToDer(pem: string): Uint8Array {
  const body = pem.replace(PEM_ARMOUR, "").replace(/\s+/g, "");
  if (!body) throw new Error("signing key is empty or not a PKCS#8 PEM");
  const binary = atob(body);
  const der = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) der[i] = binary.charCodeAt(i);
  return der;
}

// One CryptoKey per isolate, re-imported only when the key ID changes (rotation).
let cachedKey: { kid: string; key: CryptoKey } | undefined;

export async function importSigningKey(pem: string, kid: string): Promise<CryptoKey> {
  if (cachedKey && cachedKey.kid === kid) return cachedKey.key;
  const key = await crypto.subtle.importKey("pkcs8", pemToDer(pem), ALG, false, ["sign"]);
  cachedKey = { kid, key };
  return key;
}

/** Test hook: forget the cached CryptoKey. */
export function resetSigningKeyCache(): void {
  cachedKey = undefined;
}

export interface JwtClaims {
  iss: string;
  sub: string;
  aud: string;
  iat: number;
  exp: number;
}

export async function signJwt(claims: JwtClaims, key: CryptoKey, kid: string): Promise<string> {
  const header = { alg: "RS256", typ: "JWT", kid };
  const signingInput = `${base64UrlEncode(utf8(JSON.stringify(header)))}.${base64UrlEncode(utf8(JSON.stringify(claims)))}`;
  const signature = new Uint8Array(await crypto.subtle.sign(ALG, key, utf8(signingInput)));
  return `${signingInput}.${base64UrlEncode(signature)}`;
}

/** Reads the exp claim (seconds) of a JWT without verifying it (used for Google's own ID token). */
export function jwtExpiry(token: string): number | undefined {
  const payload = token.split(".")[1];
  if (!payload) return undefined;
  try {
    const claims: unknown = JSON.parse(new TextDecoder().decode(base64UrlDecode(payload)));
    if (claims && typeof claims === "object" && "exp" in claims && typeof claims.exp === "number") return claims.exp;
  } catch {
    // fall through
  }
  return undefined;
}
