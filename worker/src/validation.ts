import { HttpError } from "./types.ts";
import type { MediaKind, MediaVisibility, ValidatedUploadTarget } from "./types.ts";

export const MAX_IMAGE_BYTES = 15 * 1024 * 1024; // 15 MB
export const MAX_AUDIO_BYTES = 25 * 1024 * 1024; // 25 MB
export const MAX_VIDEO_BYTES = 150 * 1024 * 1024; // 150 MB

const PUBLIC_CATEGORIES = new Set([
  "profile_pictures",
  "feed_posts",
  "reels",
  "stories",
  "highlights",
  "profile_videos",
]);

const PRIVATE_CATEGORIES = new Set(["chat_media", "verification"]);

const IMAGE_MIME_TYPES = new Set(["image/jpeg", "image/jpg", "image/png", "image/webp"]);
const VIDEO_MIME_TYPES = new Set(["video/mp4", "video/quicktime", "video/webm"]);
const AUDIO_MIME_TYPES = new Set([
  "audio/mp4",
  "audio/m4a",
  "audio/x-m4a",
  "audio/aac",
  "audio/mpeg",
  "audio/ogg",
  "audio/webm",
]);

export function sanitizeObjectKey(rawKey: string): string {
  const trimmed = rawKey.trim().replace(/^\/+/, "").replace(/\/+$/, "");
  if (!trimmed || trimmed.length > 512) {
    throw new HttpError(400, "INVALID_OBJECT_KEY", "Object key is missing or too long.");
  }
  if (
    trimmed.includes("..") ||
    trimmed.includes("\\") ||
    trimmed.includes("//") ||
    /[\x00-\x1F\x7F]/.test(trimmed)
  ) {
    throw new HttpError(400, "INVALID_OBJECT_KEY", "Object key contains disallowed path characters.");
  }
  const segments = trimmed.split("/");
  if (segments.some((s) => !s || s === "." || s === ".." || !/^[A-Za-z0-9._-]+$/.test(s))) {
    throw new HttpError(400, "INVALID_OBJECT_KEY", "Object key contains invalid path segments.");
  }
  return trimmed;
}

export function classifyObjectKey(objectKey: string): {
  ownerUid: string;
  category: string;
  visibility: MediaVisibility;
  matchId?: string;
} {
  const clean = sanitizeObjectKey(objectKey);
  const parts = clean.split("/");

  if (parts[0] === "profile_pictures") {
    if (parts.length < 3) {
      throw new HttpError(400, "INVALID_OBJECT_KEY", "Profile picture key must follow profile_pictures/{uid}/{file}.");
    }
    return {
      ownerUid: parts[1],
      category: "profile_pictures",
      visibility: "public",
    };
  }

  if (parts[0] === "users") {
    if (parts.length < 4) {
      throw new HttpError(400, "INVALID_OBJECT_KEY", "User media key must follow users/{uid}/{category}/{file}.");
    }
    const ownerUid = parts[1];
    const category = parts[2];
    if (PUBLIC_CATEGORIES.has(category)) {
      return {
        ownerUid,
        category,
        visibility: "public",
      };
    }
    if (PRIVATE_CATEGORIES.has(category)) {
      const matchId = category === "chat_media" && parts.length >= 5 ? parts[3] : undefined;
      return {
        ownerUid,
        category,
        visibility: "private",
        matchId,
      };
    }
    throw new HttpError(400, "INVALID_CATEGORY", `Unsupported media category '${category}'.`);
  }

  throw new HttpError(
    400,
    "INVALID_OBJECT_KEY",
    "Object key must begin with 'profile_pictures/{uid}/' or 'users/{uid}/'."
  );
}

export function normalizeContentType(rawContentType: string | null | undefined): {
  contentType: string;
  mediaKind: MediaKind;
  maxBytes: number;
} {
  const clean = (rawContentType ?? "").split(";")[0].trim().toLowerCase();
  if (!clean) {
    throw new HttpError(415, "UNSUPPORTED_MEDIA_TYPE", "Content-Type header is required.");
  }
  if (IMAGE_MIME_TYPES.has(clean)) {
    return {
      contentType: clean === "image/jpg" ? "image/jpeg" : clean,
      mediaKind: "image",
      maxBytes: MAX_IMAGE_BYTES,
    };
  }
  if (VIDEO_MIME_TYPES.has(clean)) {
    return {
      contentType: clean,
      mediaKind: "video",
      maxBytes: MAX_VIDEO_BYTES,
    };
  }
  if (AUDIO_MIME_TYPES.has(clean)) {
    return {
      contentType: clean,
      mediaKind: "audio",
      maxBytes: MAX_AUDIO_BYTES,
    };
  }
  throw new HttpError(415, "UNSUPPORTED_MEDIA_TYPE", `Unsupported media MIME type '${clean}'.`);
}

export function validateUploadTarget(
  rawObjectKey: string,
  authenticatedUid: string,
  rawContentType: string | null | undefined
): ValidatedUploadTarget {
  const cleanKey = sanitizeObjectKey(rawObjectKey);
  const classified = classifyObjectKey(cleanKey);

  if (classified.ownerUid !== authenticatedUid) {
    throw new HttpError(
      403,
      "FORBIDDEN_PATH",
      "You are only authorized to upload media under your own user path."
    );
  }

  const { contentType, mediaKind, maxBytes } = normalizeContentType(rawContentType);

  if (classified.category === "profile_pictures" && mediaKind !== "image") {
    throw new HttpError(415, "UNSUPPORTED_MEDIA_TYPE", "Profile pictures must be JPEG, PNG, or WEBP images.");
  }
  if (classified.category === "verification" && mediaKind !== "image") {
    throw new HttpError(415, "UNSUPPORTED_MEDIA_TYPE", "Verification selfies must be JPEG, PNG, or WEBP images.");
  }
  if ((classified.category === "reels" || classified.category === "profile_videos") && mediaKind === "audio") {
    throw new HttpError(415, "UNSUPPORTED_MEDIA_TYPE", "Audio-only files are not supported in reels.");
  }

  return {
    objectKey: cleanKey,
    ownerUid: classified.ownerUid,
    category: classified.category,
    visibility: classified.visibility,
    mediaKind,
    contentType,
    maxBytes,
    matchId: classified.matchId,
  };
}

export function validateMediaMagicBytes(bytes: Uint8Array, contentType: string): void {
  if (bytes.byteLength <= 0) {
    throw new HttpError(400, "EMPTY_PAYLOAD", "Uploaded media file is empty.");
  }
  if (bytes.byteLength < 4) {
    throw new HttpError(400, "INVALID_MEDIA_FILE", "Uploaded file is too small to be a valid media file.");
  }

  if (contentType === "image/jpeg") {
    if (bytes[0] !== 0xff || bytes[1] !== 0xd8 || bytes[2] !== 0xff) {
      throw new HttpError(400, "INVALID_MEDIA_FILE", "File signature does not match JPEG.");
    }
    return;
  }

  if (contentType === "image/png") {
    if (bytes[0] !== 0x89 || bytes[1] !== 0x50 || bytes[2] !== 0x4e || bytes[3] !== 0x47) {
      throw new HttpError(400, "INVALID_MEDIA_FILE", "File signature does not match PNG.");
    }
    return;
  }

  if (contentType === "image/webp") {
    const riff = String.fromCharCode(bytes[0], bytes[1], bytes[2], bytes[3]);
    const webp = bytes.byteLength >= 12 ? String.fromCharCode(bytes[8], bytes[9], bytes[10], bytes[11]) : "";
    if (riff !== "RIFF" || webp !== "WEBP") {
      throw new HttpError(400, "INVALID_MEDIA_FILE", "File signature does not match WEBP.");
    }
    return;
  }

  if (contentType === "video/mp4" || contentType === "video/quicktime" || contentType === "audio/mp4" || contentType === "audio/m4a" || contentType === "audio/x-m4a") {
    // ISO BMFF containers include 'ftyp' around byte offset 4 (or 'moov'/'mdat' in rare muxes).
    const box = bytes.byteLength >= 8 ? String.fromCharCode(bytes[4], bytes[5], bytes[6], bytes[7]) : "";
    if (box !== "ftyp" && box !== "moov" && box !== "mdat" && box !== "wide" && box !== "free") {
      throw new HttpError(400, "INVALID_MEDIA_FILE", `File signature does not match ${contentType}.`);
    }
    return;
  }

  if (contentType === "video/webm" || contentType === "audio/webm") {
    if (bytes[0] !== 0x1a || bytes[1] !== 0x45 || bytes[2] !== 0xdf || bytes[3] !== 0xa3) {
      throw new HttpError(400, "INVALID_MEDIA_FILE", "File signature does not match WebM/EBML.");
    }
  }
}

export function validateParticipantListHeader(raw: string | null, ownerUid: string): string[] {
  if (!raw) return [ownerUid];
  const parsed = raw
    .split(",")
    .map((s) => s.trim())
    .filter((s) => s.length > 0 && s.length <= 128 && /^[A-Za-z0-9._-]+$/.test(s));
  const unique = Array.from(new Set([ownerUid, ...parsed])).slice(0, 10);
  return unique;
}
