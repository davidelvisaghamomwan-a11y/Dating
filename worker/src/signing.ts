import { HttpError } from "./types.ts";

export async function signHmacHex(secret: string, message: string): Promise<string> {
  if (!secret || secret.length < 16) {
    throw new HttpError(500, "SERVER_MISCONFIGURED", "MEDIA_SIGNING_SECRET is not configured.");
  }
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(message));
  return Array.from(new Uint8Array(sig))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function hexToBytes(hex: string): Uint8Array | null {
  if (!/^[0-9a-f]+$/i.test(hex) || hex.length % 2 !== 0) return null;
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = Number.parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export async function verifyHmacHex(
  secret: string,
  message: string,
  signatureHex: string
): Promise<boolean> {
  if (!secret || secret.length < 16 || !signatureHex) return false;
  const sigBytes = hexToBytes(signatureHex.trim());
  if (!sigBytes) return false;
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["verify"]
  );
  return crypto.subtle.verify("HMAC", key, sigBytes, new TextEncoder().encode(message));
}

export async function createSignedPrivateMediaUrl(
  origin: string,
  objectKey: string,
  signingSecret: string,
  ttlSeconds: number,
  nowSec: number = Math.floor(Date.now() / 1000)
): Promise<string> {
  const safeTtl = Math.max(60, Math.min(ttlSeconds, 7 * 86400));
  const exp = nowSec + safeTtl;
  const payload = `${objectKey}:${exp}`;
  const sig = await signHmacHex(signingSecret, payload);
  const encodedPath = objectKey
    .split("/")
    .map((segment) => encodeURIComponent(segment))
    .join("/");
  return `${origin}/media/private/${encodedPath}?exp=${exp}&sig=${sig}`;
}

export async function verifySignedPrivateMediaParams(
  objectKey: string,
  expParam: string | null,
  sigParam: string | null,
  signingSecret: string,
  nowSec: number = Math.floor(Date.now() / 1000)
): Promise<boolean> {
  if (!expParam || !sigParam || !signingSecret) return false;
  const exp = Number.parseInt(expParam, 10);
  if (!Number.isFinite(exp) || exp < nowSec) return false;
  return verifyHmacHex(signingSecret, `${objectKey}:${exp}`, sigParam);
}
