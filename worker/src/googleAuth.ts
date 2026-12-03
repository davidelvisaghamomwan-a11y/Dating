import { HttpError, invokeFetch } from "./types.ts";
import type { Env } from "./types.ts";

export const GOOGLE_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token";
const ALLOWED_TOKEN_HOSTS = new Set(["oauth2.googleapis.com", "accounts.google.com"]);
const TOKEN_LIFETIME_SEC = 3600;
const EXPIRY_SAFETY_MARGIN_SEC = 60;

export interface GoogleServiceAccountCredentials {
  clientEmail: string;
  privateKeyPem: string;
  tokenUri: string;
  projectId?: string;
}

export interface GoogleAccessTokenOptions {
  scopes: string[];
  nowSec?: () => number;
  fetcher?: typeof fetch;
  bypassCache?: boolean;
}

interface CachedAccessToken {
  accessToken: string;
  expiresAtSec: number;
}

const accessTokenCache = new Map<string, CachedAccessToken>();
const inFlightTokenFetches = new Map<string, Promise<string>>();

export function clearGoogleAuthCacheForTests(): void {
  accessTokenCache.clear();
  inFlightTokenFetches.clear();
}

function uint8ToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const chunk = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...chunk);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function jsonToBase64Url(value: unknown): string {
  return uint8ToBase64Url(new TextEncoder().encode(JSON.stringify(value)));
}

function base64ToUint8Array(base64: string) {
  const clean = base64.replace(/\s+/g, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function normalizePem(raw: string): string {
  return raw.replace(/\\n/g, "\n").trim();
}

function validateTokenUri(rawUri: string | undefined): string {
  const candidate = rawUri?.trim() || GOOGLE_OAUTH_TOKEN_URL;
  let parsed: URL;
  try {
    parsed = new URL(candidate);
  } catch {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "Invalid Google OAuth token_uri format.");
  }
  if (parsed.protocol !== "https:" || !ALLOWED_TOKEN_HOSTS.has(parsed.hostname.toLowerCase())) {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Google OAuth token_uri must use HTTPS on an official Google token host."
    );
  }
  return parsed.toString();
}

export function parseGoogleServiceAccountCredentials(env: Env): GoogleServiceAccountCredentials {
  const rawJson = env.GOOGLE_SERVICE_ACCOUNT_JSON?.trim() ?? "";
  let clientEmail = env.GOOGLE_SERVICE_ACCOUNT_EMAIL?.trim() ?? "";
  let privateKeyRaw = env.GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY?.trim() ?? "";
  let tokenUriRaw: string | undefined;
  let projectId: string | undefined;

  if (rawJson) {
    let parsed: Record<string, unknown>;
    try {
      parsed = JSON.parse(rawJson) as Record<string, unknown>;
    } catch {
      throw new HttpError(
        500,
        "SERVER_MISCONFIGURED",
        "GOOGLE_SERVICE_ACCOUNT_JSON is not valid JSON."
      );
    }
    if (typeof parsed.client_email === "string" && parsed.client_email.trim()) {
      clientEmail = parsed.client_email.trim();
    }
    if (typeof parsed.private_key === "string" && parsed.private_key.trim()) {
      privateKeyRaw = parsed.private_key.trim();
    }
    if (typeof parsed.token_uri === "string" && parsed.token_uri.trim()) {
      tokenUriRaw = parsed.token_uri.trim();
    }
    if (typeof parsed.project_id === "string" && parsed.project_id.trim()) {
      projectId = parsed.project_id.trim();
    }
  }

  if (!clientEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(clientEmail)) {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Google service account client_email is missing or invalid."
    );
  }

  if (!privateKeyRaw) {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Google service account private_key is not configured."
    );
  }

  const privateKeyPem = normalizePem(privateKeyRaw);
  if (privateKeyPem.includes("-----BEGIN RSA PRIVATE KEY-----")) {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Google service account private_key must be PKCS#8 (BEGIN PRIVATE KEY), not PKCS#1."
    );
  }
  if (
    !privateKeyPem.includes("-----BEGIN PRIVATE KEY-----") ||
    !privateKeyPem.includes("-----END PRIVATE KEY-----")
  ) {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Google service account private_key must be a valid PKCS#8 PEM block."
    );
  }

  return {
    clientEmail,
    privateKeyPem,
    tokenUri: validateTokenUri(tokenUriRaw),
    projectId,
  };
}

export async function importGoogleServiceAccountPrivateKey(privateKeyPem: string): Promise<CryptoKey> {
  const match = privateKeyPem.match(
    /-----BEGIN PRIVATE KEY-----([\s\S]+?)-----END PRIVATE KEY-----/
  );
  if (!match) {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "Malformed PKCS#8 private key PEM.");
  }

  let pkcs8Bytes: ReturnType<typeof base64ToUint8Array>;
  try {
    pkcs8Bytes = base64ToUint8Array(match[1]);
  } catch {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "Invalid base64 encoding in service account private key.");
  }

  try {
    return await crypto.subtle.importKey(
      "pkcs8",
      pkcs8Bytes,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["sign"]
    );
  } catch {
    throw new HttpError(
      500,
      "SERVER_MISCONFIGURED",
      "Failed to import Google service account PKCS#8 private key."
    );
  }
}

export async function createGoogleServiceAccountJwtAssertion(
  creds: GoogleServiceAccountCredentials,
  scopes: string[],
  nowSec: number = Math.floor(Date.now() / 1000)
): Promise<string> {
  const cleanScopes = Array.from(new Set(scopes.map((s) => s.trim()).filter(Boolean))).sort();
  if (cleanScopes.length === 0) {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "At least one OAuth scope is required.");
  }

  const header = { alg: "RS256", typ: "JWT" };
  const payload = {
    iss: creds.clientEmail,
    scope: cleanScopes.join(" "),
    aud: creds.tokenUri,
    iat: nowSec,
    exp: nowSec + TOKEN_LIFETIME_SEC,
  };

  const encodedHeader = jsonToBase64Url(header);
  const encodedPayload = jsonToBase64Url(payload);
  const signingInput = new TextEncoder().encode(`${encodedHeader}.${encodedPayload}`);

  const privateKey = await importGoogleServiceAccountPrivateKey(creds.privateKeyPem);
  const sigBuf = await crypto.subtle.sign({ name: "RSASSA-PKCS1-v1_5" }, privateKey, signingInput);
  return `${encodedHeader}.${encodedPayload}.${uint8ToBase64Url(new Uint8Array(sigBuf))}`;
}

export async function getGoogleServiceAccountAccessToken(
  env: Env,
  options: GoogleAccessTokenOptions
): Promise<string> {
  const creds = parseGoogleServiceAccountCredentials(env);
  const normalizedScopes = Array.from(
    new Set(options.scopes.map((s) => s.trim()).filter(Boolean))
  ).sort();
  if (normalizedScopes.length === 0) {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "At least one Google OAuth scope is required.");
  }

  const nowSec = options.nowSec?.() ?? Math.floor(Date.now() / 1000);
  const cacheKey = `${creds.clientEmail}::${creds.tokenUri}::${normalizedScopes.join(" ")}`;

  if (!options.bypassCache) {
    const cached = accessTokenCache.get(cacheKey);
    if (cached && nowSec < cached.expiresAtSec - EXPIRY_SAFETY_MARGIN_SEC) {
      return cached.accessToken;
    }

    const existingInFlight = inFlightTokenFetches.get(cacheKey);
    if (existingInFlight && !options.fetcher) {
      return existingInFlight;
    }
  }

  const customFetcher =
    options.fetcher && options.fetcher !== globalThis.fetch ? options.fetcher : undefined;
  const fetchPromise = (async () => {
    const assertion = await createGoogleServiceAccountJwtAssertion(creds, normalizedScopes, nowSec);
    const body = new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    });

    const response = await invokeFetch(customFetcher, creds.tokenUri, {
      method: "POST",
      headers: {
        "Content-Type": "application/x-www-form-urlencoded",
        Accept: "application/json",
      },
      body: body.toString(),
    });

    if (!response.ok) {
      const errJson = (await response.json().catch(() => null)) as
        | { error?: string; error_description?: string }
        | null;
      const errCode = errJson?.error ? ` (${errJson.error})` : "";
      throw new HttpError(
        502,
        "GOOGLE_AUTH_FAILED",
        `Google service account OAuth2 token exchange failed with status ${response.status}${errCode}.`
      );
    }

    const tokenJson = (await response.json().catch(() => null)) as
      | { access_token?: unknown; expires_in?: unknown }
      | null;
    const accessToken = typeof tokenJson?.access_token === "string" ? tokenJson.access_token.trim() : "";
    if (!accessToken) {
      throw new HttpError(
        502,
        "GOOGLE_AUTH_FAILED",
        "Google OAuth2 response did not contain an access_token."
      );
    }

    const rawExpiresIn =
      typeof tokenJson?.expires_in === "number" && Number.isFinite(tokenJson.expires_in)
        ? tokenJson.expires_in
        : TOKEN_LIFETIME_SEC;
    const clampedLifetime = Math.max(60, Math.min(Math.floor(rawExpiresIn), TOKEN_LIFETIME_SEC));

    accessTokenCache.set(cacheKey, {
      accessToken,
      expiresAtSec: nowSec + clampedLifetime,
    });

    return accessToken;
  })();

  if (!options.bypassCache && !options.fetcher) {
    inFlightTokenFetches.set(cacheKey, fetchPromise);
  }
  try {
    return await fetchPromise;
  } finally {
    inFlightTokenFetches.delete(cacheKey);
  }
}
