#!/usr/bin/env bash
set -euo pipefail

BASE="https://v3-cinemeta.strem.io"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

fetch_json() {
  local url="$1" output="$2"
  curl --fail --silent --show-error --location \
    --retry 3 --retry-delay 2 --connect-timeout 15 --max-time 45 \
    -H 'Accept: application/json' \
    -H 'User-Agent: LunzTV/2.3 (catalog preflight)' \
    "$url" -o "$output"
  jq -e . "$output" >/dev/null
}

echo "Checking Cinemeta manifest..."
fetch_json "$BASE/manifest.json" "$TMP_DIR/manifest.json"
jq -e '.resources | index("catalog")' "$TMP_DIR/manifest.json" >/dev/null
jq -e '.resources | index("meta")' "$TMP_DIR/manifest.json" >/dev/null
jq -e '.types | (index("movie") != null and index("series") != null)' "$TMP_DIR/manifest.json" >/dev/null

check_catalog() {
  local type="$1" catalog="$2" response id meta
  response="$TMP_DIR/$type.json"
  echo "Checking $type catalog..."
  fetch_json "$BASE/catalog/$type/$catalog.json" "$response"
  jq -e '.metas | length > 0' "$response" >/dev/null
  id="$(jq -r '.metas[0].id // empty' "$response")"
  [[ "$id" =~ ^tt[0-9]+$ ]] || { echo "Invalid IMDb id in $type catalog: $id" >&2; exit 1; }

  meta="$TMP_DIR/$type-meta.json"
  echo "Checking $type metadata for $id..."
  fetch_json "$BASE/meta/$type/$id.json" "$meta"
  jq -e --arg id "$id" '.meta.id == $id and (.meta.name | type == "string" and length > 0)' "$meta" >/dev/null
  jq -e '.meta.poster | type == "string" and startswith("http")' "$meta" >/dev/null
}

check_catalog movie top
check_catalog series top

echo "Checking catalog search..."
fetch_json "$BASE/catalog/movie/top/search=The%20Matrix.json" "$TMP_DIR/search.json"
jq -e '.metas | length > 0' "$TMP_DIR/search.json" >/dev/null

echo "Cinemeta catalog preflight passed: movie, series, metadata, posters and search are live."
