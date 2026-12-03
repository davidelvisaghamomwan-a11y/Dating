import { HttpError, invokeFetch } from "./types.ts";
import type { VerifiedFirebaseUser } from "./types.ts";

const FIREBASE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

export interface JwkWithMeta extends JsonWebKey {
  kid?: string;
  alg?: string;
  use?: string;
}

interface JwksCacheEntry {
  keysByKid: Map<string, CryptoKey>;
  expiresAtMs: number;
}

let inMemoryJwksCache: JwksCacheEntry | null = null;

export function base64UrlToUint8Array(input: string): Uint8Array {
  const padded = input.replace(/-/g, "+").replace(/_/g, "/") +
    "=".repeat((4 - (input.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function parseJsonBase64Url<T>(segment: string, label: string): T {
  try {
    const bytes = base64UrlToUint8Array(segment);
    const json = new TextDecoder().decode(bytes);
    return JSON.parse(json) as T;
  } catch {
    throw new HttpError(401, "INVALID_TOKEN", `Malformed Firebase ID token ${label}.`);
  }
}

function parseMaxAgeSeconds(cacheControl: string | null): number {
  if (!cacheControl) return 300;
  const match = cacheControl.match(/max-age=(\d+)/i);
  const parsed = match ? Number.parseInt(match[1], 10) : 300;
  return Number.isFinite(parsed) && parsed > 0 ? Math.min(parsed, 3600) : 300;
}

async function importRs256Key(jwk: JwkWithMeta): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );
}

async function fetchJwksKeys(
  fetcher: typeof fetch | undefined,
  forceRefresh: boolean
): Promise<Map<string, CryptoKey>> {
  const now = Date.now();
  if (!forceRefresh && inMemoryJwksCache && now < inMemoryJwksCache.expiresAtMs) {
    return inMemoryJwksCache.keysByKid;
  }

  const res = await invokeFetch(fetcher, FIREBASE_JWKS_URL, {
    headers: { Accept: "application/json" },
  });
  if (!res.ok) {
    throw new HttpError(503, "AUTH_KEYS_UNAVAILABLE", "Unable to fetch Firebase verification keys.");
  }

  const data = (await res.json()) as { keys?: JwkWithMeta[] };
  if (!Array.isArray(data.keys) || data.keys.length === 0) {
    throw new HttpError(503, "AUTH_KEYS_UNAVAILABLE", "Firebase verification key set was empty.");
  }

  const map = new Map<string, CryptoKey>();
  for (const jwk of data.keys) {
    if (jwk.kid && jwk.kty === "RSA") {
      try {
        const key = await importRs256Key(jwk);
        map.set(jwk.kid, key);
      } catch {
        // Ignore unimportable key entries while loading valid ones.
      }
    }
  }

  if (map.size === 0) {
    throw new HttpError(503, "AUTH_KEYS_UNAVAILABLE", "No usable RSA Firebase verification keys found.");
  }

  const maxAgeSec = parseMaxAgeSeconds(res.headers.get("cache-control"));
  inMemoryJwksCache = {
    keysByKid: map,
    expiresAtMs: now + maxAgeSec * 1000,
  };
  return map;
}

export function clearJwksCacheForTests(): void {
  inMemoryJwksCache = null;
}

export function extractBearerToken(request: Request): string {
  const header = request.headers.get("Authorization")?.trim() ?? "";
  if (!header.toLowerCase().startsWith("bearer ")) {
    throw new HttpError(401, "AUTH_REQUIRED", "Missing Authorization: Bearer <firebase_id_token> header.");
  }
  const token = header.slice(7).trim();
  if (!token) {
    throw new HttpError(401, "AUTH_REQUIRED", "Empty Bearer token.");
  }
  return token;
}

export interface VerifyTokenOptions {
  projectId: string;
  nowSec?: number;
  fetcher?: typeof fetch;
  overrideKeyByKid?: (kid: string) => Promise<CryptoKey | null>;
}

export async function verifyFirebaseIdToken(
  token: string,
  options: VerifyTokenOptions
): Promise<VerifiedFirebaseUser> {
  const projectId = options.projectId.trim();
  if (!projectId) {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "FIREBASE_PROJECT_ID is not configured.");
  }

  const parts = token.split(".");
  if (parts.length !== 3 || parts.some((p) => !p)) {
    throw new HttpError(401, "INVALID_TOKEN", "Invalid JWT structure.");
  }

  const [encodedHeader, encodedPayload, encodedSig] = parts;
  const header = parseJsonBase64Url<{ alg?: string; kid?: string; typ?: string }>(
    encodedHeader,
    "header"
  );
  const payload = parseJsonBase64Url<Record<string, unknown>>(encodedPayload, "payload");

  if (header.alg !== "RS256" || !header.kid || typeof header.kid !== "string") {
    throw new HttpError(401, "INVALID_TOKEN", "Unsupported JWT algorithm or missing key ID.");
  }

  const nowSec = options.nowSec ?? Math.floor(Date.now() / 1000);
  const expectedIss = `https://securetoken.google.com/${projectId}`;

  if (payload.iss !== expectedIss) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase token issuer mismatch.");
  }
  if (payload.aud !== projectId) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase token audience mismatch.");
  }

  const sub = typeof payload.sub === "string" ? payload.sub.trim() : "";
  if (!sub || sub.length > 128) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase token subject (uid) is missing or invalid.");
  }
  if (typeof payload.user_id === "string" && payload.user_id !== sub) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase token user_id does not match sub.");
  }

  const exp = typeof payload.exp === "number" ? payload.exp : 0;
  const iat = typeof payload.iat === "number" ? payload.iat : 0;
  const authTime = typeof payload.auth_time === "number" ? payload.auth_time : iat;

  if (!Number.isFinite(exp) || exp <= nowSec) {
    throw new HttpError(401, "TOKEN_EXPIRED", "Firebase ID token has expired.");
  }
  if (!Number.isFinite(iat) || iat > nowSec + 300) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase ID token issued-at timestamp is invalid.");
  }
  if (!Number.isFinite(authTime) || authTime > nowSec + 300) {
    throw new HttpError(401, "INVALID_TOKEN", "Firebase ID token auth_time timestamp is invalid.");
  }

  let verifyKey: CryptoKey | null = null;
  if (options.overrideKeyByKid) {
    verifyKey = await options.overrideKeyByKid(header.kid);
  } else {
    let keys = await fetchJwksKeys(options.fetcher, false);
    verifyKey = keys.get(header.kid) ?? null;
    if (!verifyKey) {
      keys = await fetchJwksKeys(options.fetcher, true);
      verifyKey = keys.get(header.kid) ?? null;
    }
  }

  if (!verifyKey) {
    throw new HttpError(401, "INVALID_TOKEN", "Unable to match Firebase signing key.");
  }

  const signingInput = new TextEncoder().encode(`${encodedHeader}.${encodedPayload}`);
  const signatureBytes = base64UrlToUint8Array(encodedSig);
  const valid = await crypto.subtle.verify(
    { name: "RSASSA-PKCS1-v1_5" },
    verifyKey,
    signatureBytes,
    signingInput
  );
  if (!valid) {
    throw new HttpError(401, "INVALID_SIGNATURE", "Firebase ID token signature verification failed.");
  }

  return {
    uid: sub,
    email: typeof payload.email === "string" ? payload.email : undefined,
    emailVerified: payload.email_verified === true,
    claims: payload,
  };
}
