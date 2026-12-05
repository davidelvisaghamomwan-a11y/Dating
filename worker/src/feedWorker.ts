/**
 * Cloudflare Worker Feed & Discovery Handler
 * Reads pre-cached JSON snapshots from KV namespace binding (FEED_KV).
 *
 * wrangler.toml configuration example:
 * [vars]
 * ENVIRONMENT = "production"
 *
 * [[kv_namespaces]]
 * binding = "FEED_KV"
 * id = "your_kv_namespace_id_here"
 */

export interface Env {
  FEED_KV: KVNamespace;
}

export async function handleFeedRequest(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname;

  const corsHeaders = {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization",
    "Cache-Control": "public, max-age=60",
  };

  if (request.method === "OPTIONS") {
    return new Response(null, { headers: corsHeaders });
  }

  try {
    let kvKey = "feed_posts";
    if (path.includes("/reels")) {
      kvKey = "video_reels";
    } else if (path.includes("/discovery")) {
      kvKey = "discovery_profiles";
    }

    const cachedJson = await env.FEED_KV.get(kvKey);
    if (!cachedJson) {
      return new Response(JSON.stringify([]), {
        status: 200,
        headers: { "Content-Type": "application/json", ...corsHeaders },
      });
    }

    return new Response(cachedJson, {
      status: 200,
      headers: { "Content-Type": "application/json", ...corsHeaders },
    });
  } catch (err: any) {
    return new Response(JSON.stringify({ error: err.message || "Internal Worker Error" }), {
      status: 500,
      headers: { "Content-Type": "application/json", ...corsHeaders },
    });
  }
}
