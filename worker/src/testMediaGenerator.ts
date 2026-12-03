import {
  getCloudinaryConfig,
  uploadPublicMediaToCloudinary,
} from "./cloudinary.ts";
import type { Env } from "./types.ts";

export interface GeneratedTestMediaUpload {
  assetId: string;
  objectKey: string;
  mediaUrl: string;
  originalUrl: string;
  thumbnailUrl?: string;
  cloudinaryPublicId?: string;
  resourceType: "image";
  byteSize: number;
}

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[n] = c >>> 0;
  }
  return table;
})();

function crc32(bytes: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) {
    c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function adler32(bytes: Uint8Array): number {
  let a = 1;
  let b = 0;
  const MOD = 65521;
  for (let i = 0; i < bytes.length; i++) {
    a = (a + bytes[i]) % MOD;
    b = (b + a) % MOD;
  }
  return ((b << 16) | a) >>> 0;
}

function writeU32BE(buf: Uint8Array, offset: number, val: number): void {
  buf[offset] = (val >>> 24) & 0xff;
  buf[offset + 1] = (val >>> 16) & 0xff;
  buf[offset + 2] = (val >>> 8) & 0xff;
  buf[offset + 3] = val & 0xff;
}

function makePngChunk(type: string, data: Uint8Array): Uint8Array {
  const out = new Uint8Array(12 + data.length);
  writeU32BE(out, 0, data.length);
  out[4] = type.charCodeAt(0);
  out[5] = type.charCodeAt(1);
  out[6] = type.charCodeAt(2);
  out[7] = type.charCodeAt(3);
  out.set(data, 8);
  const crc = crc32(out.subarray(4, 8 + data.length));
  writeU32BE(out, 8 + data.length, crc);
  return out;
}

function zlibStore(raw: Uint8Array): Uint8Array {
  const MAX_BLOCK = 65535;
  const blockCount = Math.max(1, Math.ceil(raw.length / MAX_BLOCK));
  const out = new Uint8Array(2 + raw.length + blockCount * 5 + 4);
  let pos = 0;
  // Zlib header: CM=8, CINFO=7 (0x78), FCHECK so 0x7801 % 31 == 0
  out[pos++] = 0x78;
  out[pos++] = 0x01;

  for (let offset = 0; offset < raw.length || offset === 0; offset += MAX_BLOCK) {
    const end = Math.min(offset + MAX_BLOCK, raw.length);
    const len = end - offset;
    const isFinal = end >= raw.length ? 1 : 0;
    out[pos++] = isFinal;
    out[pos++] = len & 0xff;
    out[pos++] = (len >>> 8) & 0xff;
    const nlen = (~len) & 0xffff;
    out[pos++] = nlen & 0xff;
    out[pos++] = (nlen >>> 8) & 0xff;
    if (len > 0) {
      out.set(raw.subarray(offset, end), pos);
      pos += len;
    }
    if (raw.length === 0) break;
  }

  writeU32BE(out, pos, adler32(raw));
  return out;
}

function encodeRgbaPng(width: number, height: number, rgba: Uint8Array): Uint8Array {
  const stride = 1 + width * 4;
  const raw = new Uint8Array(stride * height);
  for (let y = 0; y < height; y++) {
    const rowStart = y * stride;
    raw[rowStart] = 0; // filter type 0 (None)
    raw.set(rgba.subarray(y * width * 4, (y + 1) * width * 4), rowStart + 1);
  }

  const ihdr = new Uint8Array(13);
  writeU32BE(ihdr, 0, width);
  writeU32BE(ihdr, 4, height);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const signature = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
  const ihdrChunk = makePngChunk("IHDR", ihdr);
  const idatChunk = makePngChunk("IDAT", zlibStore(raw));
  const iendChunk = makePngChunk("IEND", new Uint8Array(0));

  const png = new Uint8Array(signature.length + ihdrChunk.length + idatChunk.length + iendChunk.length);
  let off = 0;
  for (const part of [signature, ihdrChunk, idatChunk, iendChunk]) {
    png.set(part, off);
    off += part.length;
  }
  return png;
}

function hashSeed(seed: string): number {
  let h = 2166136261;
  for (let i = 0; i < seed.length; i++) {
    h ^= seed.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

function hslToRgb(hDeg: number, s: number, l: number): [number, number, number] {
  const h = ((hDeg % 360) + 360) % 360 / 360;
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  const hue2rgb = (t: number) => {
    let x = t;
    if (x < 0) x += 1;
    if (x > 1) x -= 1;
    if (x < 1 / 6) return p + (q - p) * 6 * x;
    if (x < 1 / 2) return q;
    if (x < 2 / 3) return p + (q - p) * (2 / 3 - x) * 6;
    return p;
  };
  return [
    Math.round(hue2rgb(h + 1 / 3) * 255),
    Math.round(hue2rgb(h) * 255),
    Math.round(hue2rgb(h - 1 / 3) * 255),
  ];
}

function lerpChannel(a: number, b: number, t: number): number {
  return Math.max(0, Math.min(255, Math.round(a + (b - a) * t)));
}

/**
 * Generates a deterministic, valid RGBA PNG for test avatars, feed posts, or stories.
 * Uses pure stored DEFLATE so it executes cleanly in both Cloudflare Workers and Node.js.
 */
export function generateSyntheticPng(
  seed: string,
  variant: "avatar" | "post" | "story"
): Uint8Array {
  const width = variant === "avatar" ? 96 : variant === "story" ? 108 : 128;
  const height = variant === "avatar" ? 96 : variant === "story" ? 160 : 128;
  const rgba = new Uint8Array(width * height * 4);

  const h = hashSeed(`${variant}:${seed}`);
  const hueA = h % 360;
  const hueB = (hueA + 42 + ((h >>> 8) % 80)) % 360;
  const accentHue = (hueA + 165) % 360;

  const topRgb = hslToRgb(hueA, 0.72, variant === "avatar" ? 0.46 : 0.42);
  const bottomRgb = hslToRgb(hueB, 0.68, variant === "avatar" ? 0.30 : 0.24);
  const glowRgb = hslToRgb(accentHue, 0.85, 0.72);
  const avatarSilhouetteRgb = hslToRgb((hueA + 18) % 360, 0.32, 0.92);

  const cx = width * (0.28 + ((h >>> 12) % 45) / 100);
  const cy = height * (0.25 + ((h >>> 16) % 35) / 100);
  const radius = Math.min(width, height) * 0.28;

  for (let y = 0; y < height; y++) {
    const ty = y / Math.max(1, height - 1);
    for (let x = 0; x < width; x++) {
      const tx = x / Math.max(1, width - 1);
      const diag = ty * 0.7 + tx * 0.3;
      let r = lerpChannel(topRgb[0], bottomRgb[0], diag);
      let g = lerpChannel(topRgb[1], bottomRgb[1], diag);
      let b = lerpChannel(topRgb[2], bottomRgb[2], diag);

      if (variant === "avatar") {
        // Stylized centered avatar portrait silhouette + soft rim ring
        const dx = x - width / 2;
        const dyHead = y - height * 0.37;
        const dyTorso = (y - height * 0.82) * 0.72;
        const inHead = dx * dx + dyHead * dyHead <= (width * 0.19) ** 2;
        const inTorso = dx * dx + dyTorso * dyTorso <= (width * 0.34) ** 2 && y >= height * 0.56;
        const ringDist = Math.abs(Math.hypot(dx, y - height / 2) - width * 0.44);

        if (inHead || inTorso) {
          r = avatarSilhouetteRgb[0];
          g = avatarSilhouetteRgb[1];
          b = avatarSilhouetteRgb[2];
        } else if (ringDist < 2.2) {
          r = lerpChannel(r, glowRgb[0], 0.75);
          g = lerpChannel(g, glowRgb[1], 0.75);
          b = lerpChannel(b, glowRgb[2], 0.75);
        }
      } else {
        // Scenic/editorial sun-halo + layered horizon wave composition
        const dist = Math.hypot(x - cx, y - cy);
        if (dist < radius) {
          const glowStrength = (1 - dist / radius) * 0.78;
          r = lerpChannel(r, glowRgb[0], glowStrength);
          g = lerpChannel(g, glowRgb[1], glowStrength);
          b = lerpChannel(b, glowRgb[2], glowStrength);
        }
        const waveY = height * (0.62 + 0.08 * Math.sin(tx * 5.2 + (h % 7)));
        if (y >= waveY) {
          const shade = 0.45 + 0.25 * ((y - waveY) / Math.max(1, height - waveY));
          r = Math.round(r * (1 - shade));
          g = Math.round(g * (1 - shade));
          b = Math.round(b * (1 - shade * 0.6));
        }
      }

      const idx = (y * width + x) * 4;
      rgba[idx] = r;
      rgba[idx + 1] = g;
      rgba[idx + 2] = b;
      rgba[idx + 3] = 255;
    }
  }

  return encodeRgbaPng(width, height, rgba);
}

export async function uploadTestMediaAsset(params: {
  env: Env;
  workerOrigin: string;
  ownerUid: string;
  testCommunityId: string;
  category: "profile_pictures" | "feed_posts" | "stories";
  assetId: string;
  seed: string;
  variant: "avatar" | "post" | "story";
  fetcher?: typeof fetch;
}): Promise<GeneratedTestMediaUpload> {
  const {
    env,
    workerOrigin,
    ownerUid,
    testCommunityId,
    category,
    assetId,
    seed,
    variant,
    fetcher = fetch,
  } = params;

  const bytes = generateSyntheticPng(seed, variant);
  const objectKey =
    category === "profile_pictures"
      ? `profile_pictures/${ownerUid}/${assetId}.png`
      : `users/${ownerUid}/${category}/${assetId}.png`;

  const uploadedAt = new Date().toISOString();
  await env.KINDRED_PUBLIC.put(objectKey, bytes, {
    httpMetadata: {
      contentType: "image/png",
      cacheControl: "public, max-age=31536000, immutable",
    },
    customMetadata: {
      ownerUid,
      category,
      visibility: "public",
      mediaKind: "image",
      isTestMedia: "true",
      testCommunityId,
      assetId,
      uploadedAt,
    },
  });

  const cleanOrigin = workerOrigin.replace(/\/+$/, "");
  const encodedPath = objectKey
    .split("/")
    .map((seg) => encodeURIComponent(seg))
    .join("/");
  const originalUrl = `${cleanOrigin}/media/public/${encodedPath}`;
  const cloudinaryConfig = getCloudinaryConfig(env);

  if (cloudinaryConfig) {
    try {
      const cloud = await uploadPublicMediaToCloudinary(
        cloudinaryConfig,
        bytes,
        "image/png",
        "image",
        objectKey,
        fetcher
      );
      return {
        assetId,
        objectKey,
        mediaUrl: cloud.optimizedUrl,
        originalUrl,
        thumbnailUrl: cloud.thumbnailUrl,
        cloudinaryPublicId: cloud.publicId,
        resourceType: "image",
        byteSize: bytes.byteLength,
      };
    } catch (err) {
      await env.KINDRED_PUBLIC.delete(objectKey).catch(() => undefined);
      throw err;
    }
  }

  return {
    assetId,
    objectKey,
    mediaUrl: originalUrl,
    originalUrl,
    resourceType: "image",
    byteSize: bytes.byteLength,
  };
}
