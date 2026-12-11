/**
 * LunzTV TMDB Worker
 *
 * A small Cloudflare Worker that keeps the TMDB credential server-side.
 * The Android app talks to this Worker using the normal TMDB v3 paths.
 *
 * Configure TMDB_KEY as a Cloudflare Worker Secret. Never commit the key.
 */
const TMDB_ORIGIN = "https://api.themoviedb.org";
const FRESH_SECONDS = 30 * 24 * 60 * 60;
const STALE_SECONDS = 90 * 24 * 60 * 60;
const TRENDING_FRESH_SECONDS = 15 * 60;
const TRENDING_STALE_SECONDS = 24 * 60 * 60;
const UPSTREAM_TIMEOUT_MS = 8_000;

export default {
  async fetch(request, env, context) {
    const requestId = crypto.randomUUID();

    if (request.method !== "GET") {
      return jsonError(405, "method_not_allowed", requestId, { Allow: "GET" });
    }
    if (!env.TMDB_KEY) {
      return jsonError(503, "tmdb_key_not_configured", requestId);
    }

    const incoming = new URL(request.url);
    if (!incoming.pathname.startsWith("/3/")) {
      return jsonError(404, "not_found", requestId);
    }

    // The client cannot override the server-side credential or create duplicate cache keys.
    incoming.searchParams.delete("api_key");
    incoming.searchParams.sort();

    const cacheKey = new Request(incoming.toString(), { method: "GET" });
    const cache = caches.default;
    const cached = await cache.match(cacheKey);
    const policy = cachePolicy(incoming.pathname);
    const cachedAt = cached ? Number(cached.headers.get("X-LunzTV-Cached-At")) : NaN;
    const age = Number.isFinite(cachedAt) ? Math.max(0, (Date.now() - cachedAt) / 1000) : Infinity;

    if (cached && age <= policy.freshSeconds) {
      return clientResponse(cached, policy.freshSeconds, requestId, "HIT");
    }

    const upstream = new URL(TMDB_ORIGIN + incoming.pathname + incoming.search);
    upstream.searchParams.set("api_key", env.TMDB_KEY);

    try {
      const response = await fetch(upstream.toString(), {
        headers: { Accept: "application/json", "X-LunzTV-Request-Id": requestId },
        signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS),
      });
      const body = await response.text();

      if (response.ok) {
        try {
          JSON.parse(body);
        } catch {
          return jsonError(502, "invalid_tmdb_json", requestId);
        }

        const stored = new Response(body, {
          status: response.status,
          headers: response.headers,
        });
        stored.headers.set("Cache-Control", `public, max-age=${policy.staleSeconds}`);
        stored.headers.set("X-LunzTV-Cached-At", Date.now().toString());
        context.waitUntil(cache.put(cacheKey, stored.clone()));
        return clientResponse(stored, policy.freshSeconds, requestId, "MISS");
      }

      if (cached && response.status >= 500) {
        return clientResponse(cached, 0, requestId, "STALE");
      }

      const failed = new Response(body, {
        status: response.status,
        headers: response.headers,
      });
      failed.headers.set("Cache-Control", "no-store");
      applyCommonHeaders(failed.headers, requestId);
      return failed;
    } catch (error) {
      if (cached) return clientResponse(cached, 0, requestId, "STALE");
      return jsonError(
        502,
        error?.name === "TimeoutError" ? "tmdb_timeout" : "tmdb_unavailable",
        requestId
      );
    }
  },
};

function cachePolicy(pathname) {
  const trending = /^\/3\/trending\/(movie|tv)\/(day|week)$/.test(pathname);
  return trending
    ? { freshSeconds: TRENDING_FRESH_SECONDS, staleSeconds: TRENDING_STALE_SECONDS }
    : { freshSeconds: FRESH_SECONDS, staleSeconds: STALE_SECONDS };
}

function clientResponse(source, maxAge, requestId, cacheStatus) {
  const response = new Response(source.body, source);
  response.headers.set("Cache-Control", `public, max-age=${Math.max(0, maxAge)}`);
  response.headers.set("X-LunzTV-Cache", cacheStatus);
  applyCommonHeaders(response.headers, requestId);
  return response;
}

function jsonError(status, code, requestId, extraHeaders = {}) {
  const response = Response.json(
    { error: code, request_id: requestId },
    { status, headers: extraHeaders }
  );
  response.headers.set("Cache-Control", "no-store");
  applyCommonHeaders(response.headers, requestId);
  return response;
}

function applyCommonHeaders(headers, requestId) {
  headers.set("Access-Control-Allow-Origin", "*");
  headers.set("X-LunzTV-Request-Id", requestId);
  headers.set("Vary", "Accept-Encoding");
}
