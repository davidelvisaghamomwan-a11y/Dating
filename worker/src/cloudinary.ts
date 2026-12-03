import { HttpError, invokeFetch } from "./types.ts";
import type { Env, MediaKind } from "./types.ts";

export interface CloudinaryConfig {
  cloudName: string;
  apiKey: string;
  apiSecret: string;
}

export interface CloudinaryUploadResult {
  publicId: string;
  resourceType: "image" | "video";
  optimizedUrl: string;
  thumbnailUrl: string;
}

export function getCloudinaryConfig(env: Env): CloudinaryConfig | null {
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() ?? "";
  const apiKey = env.CLOUDINARY_API_KEY?.trim() ?? "";
  const apiSecret = env.CLOUDINARY_API_SECRET?.trim() ?? "";
  if (!cloudName || !apiKey || !apiSecret) return null;
  return { cloudName, apiKey, apiSecret };
}

export async function sha1Hex(input: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(input));
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

/**
 * Computes Cloudinary's canonical parameter signature:
 * sort params alphabetically (`key=value` joined by `&`), append apiSecret, SHA-1 hex.
 */
export async function generateCloudinarySignature(
  params: Record<string, string>,
  apiSecret: string
): Promise<string> {
  const serialized = Object.keys(params)
    .filter((k) => params[k] !== undefined && params[k] !== "")
    .sort()
    .map((k) => `${k}=${params[k]}`)
    .join("&");
  return sha1Hex(`${serialized}${apiSecret}`);
}

export function objectKeyToCloudinaryPublicId(objectKey: string): string {
  const noExt = objectKey.replace(/\.[^/.]+$/, "");
  return `kindred/${noExt}`;
}

export function buildOptimizedDeliveryUrls(
  cloudName: string,
  publicId: string,
  resourceType: "image" | "video",
  version?: number
): { optimizedUrl: string; thumbnailUrl: string } {
  const encodedId = publicId
    .split("/")
    .map((part) => encodeURIComponent(part))
    .join("/");
  const verSegment = version && version > 0 ? `/v${version}` : "";

  if (resourceType === "video") {
    return {
      optimizedUrl: `https://res.cloudinary.com/${encodeURIComponent(cloudName)}/video/upload/f_auto,q_auto,vc_auto${verSegment}/${encodedId}.mp4`,
      thumbnailUrl: `https://res.cloudinary.com/${encodeURIComponent(cloudName)}/video/upload/so_0,w_720,c_limit,f_jpg,q_auto${verSegment}/${encodedId}.jpg`,
    };
  }

  return {
    optimizedUrl: `https://res.cloudinary.com/${encodeURIComponent(cloudName)}/image/upload/f_auto,q_auto,c_limit,w_1440${verSegment}/${encodedId}`,
    thumbnailUrl: `https://res.cloudinary.com/${encodeURIComponent(cloudName)}/image/upload/f_auto,q_auto,c_limit,w_480${verSegment}/${encodedId}`,
  };
}

export async function uploadPublicMediaToCloudinary(
  config: CloudinaryConfig,
  bytes: Uint8Array,
  contentType: string,
  mediaKind: MediaKind,
  objectKey: string,
  fetcher?: typeof fetch
): Promise<CloudinaryUploadResult> {
  if (mediaKind === "audio") {
    throw new HttpError(400, "INVALID_MEDIA_KIND", "Audio attachments should not be uploaded to public Cloudinary.");
  }

  const resourceType: "image" | "video" = mediaKind === "video" ? "video" : "image";
  const publicId = objectKeyToCloudinaryPublicId(objectKey);
  const timestamp = String(Math.floor(Date.now() / 1000));

  const signedParams: Record<string, string> = {
    overwrite: "true",
    public_id: publicId,
    timestamp,
  };
  const signature = await generateCloudinarySignature(signedParams, config.apiSecret);

  const form = new FormData();
  const fileName = objectKey.split("/").pop() ?? "media";
  form.append("file", new Blob([bytes], { type: contentType }), fileName);
  form.append("api_key", config.apiKey);
  form.append("timestamp", timestamp);
  form.append("public_id", publicId);
  form.append("overwrite", "true");
  form.append("signature", signature);

  const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(config.cloudName)}/${resourceType}/upload`;
  const res = await invokeFetch(fetcher, endpoint, {
    method: "POST",
    body: form,
  });

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new HttpError(
      502,
      "CLOUDINARY_UPLOAD_FAILED",
      `Cloudinary upload failed (${res.status}): ${errText.slice(0, 200)}`
    );
  }

  const json = (await res.json()) as {
    public_id?: string;
    version?: number;
    secure_url?: string;
  };
  const resolvedPublicId = json.public_id?.trim() || publicId;
  const urls = buildOptimizedDeliveryUrls(config.cloudName, resolvedPublicId, resourceType, json.version);

  return {
    publicId: resolvedPublicId,
    resourceType,
    optimizedUrl: urls.optimizedUrl,
    thumbnailUrl: urls.thumbnailUrl,
  };
}

export async function deletePublicMediaFromCloudinary(
  config: CloudinaryConfig,
  objectKey: string,
  resourceTypeHint?: "image" | "video",
  fetcher?: typeof fetch
): Promise<void> {
  const publicId = objectKeyToCloudinaryPublicId(objectKey);
  const candidates: Array<"image" | "video"> = resourceTypeHint
    ? [resourceTypeHint]
    : /\.(mp4|mov|webm)$/i.test(objectKey)
      ? ["video"]
      : ["image"];

  for (const resourceType of candidates) {
    const timestamp = String(Math.floor(Date.now() / 1000));
    const signature = await generateCloudinarySignature(
      { invalidate: "true", public_id: publicId, timestamp },
      config.apiSecret
    );
    const form = new FormData();
    form.append("public_id", publicId);
    form.append("api_key", config.apiKey);
    form.append("timestamp", timestamp);
    form.append("invalidate", "true");
    form.append("signature", signature);

    const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(config.cloudName)}/${resourceType}/destroy`;
    await invokeFetch(fetcher, endpoint, { method: "POST", body: form }).catch(() => undefined);
  }
}
