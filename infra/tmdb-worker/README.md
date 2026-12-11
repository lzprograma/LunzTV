# LunzTV TMDB Worker

This Cloudflare Worker lets LunzTV use the normal TMDB v3 API paths without embedding a TMDB key in the Android APK.

## 1. Deploy the Worker

1. Create a free Cloudflare account and open **Workers & Pages**.
2. Create a Worker named `luntv-tmdb` (or another name).
3. Replace its starter code with `index.js` from this folder and deploy.
4. Open **Settings → Variables and Secrets**.
5. Add a secret named exactly `TMDB_KEY` containing a TMDB API v3 key that you are authorized to use.
6. Deploy again and copy the Worker URL, for example `https://luntv-tmdb.<your-subdomain>.workers.dev`.

The TMDB key stays in Cloudflare and is never added to Git or the APK.

## 2. Test the Worker

Open this URL in a browser, replacing the host with your Worker:

```text
https://luntv-tmdb.<your-subdomain>.workers.dev/3/search/movie?query=Oppenheimer
```

A successful response is TMDB JSON. An error `tmdb_key_not_configured` means the Worker Secret is missing or misspelled.

## 3. Build LunzTV to use the Worker

In the LunzTV project root, add this line to `local.properties`:

```properties
TMDB_API_BASE_URL=https://luntv-tmdb.<your-subdomain>.workers.dev/3/
```

Then build/install the app normally. The base URL must end in `/3/`. If the property is absent, the app keeps using the official TMDB endpoint and its existing `TMDB_API_KEY` behavior.

Alternatively, set the environment variable `TMDB_API_BASE_URL` for the Gradle build.

## Notes

- The Worker only accepts GET requests under `/3/`.
- Client-supplied `api_key` query parameters are discarded; the Worker always uses its server-side secret.
- JSON responses are edge-cached. Trending data has a shorter cache window; previously cached data can be served during upstream failures.
- TMDB poster/backdrop images are loaded directly from TMDB's image CDN and do not need this Worker.
- This Worker is an independent implementation of the documented proxy pattern; it does not copy OwnTV's GPL-3.0 source code.
- This product uses the TMDB API but is not endorsed or certified by TMDB. Follow TMDB's attribution and usage requirements.
