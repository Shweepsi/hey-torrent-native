#!/usr/bin/env bash
# Vraies affiches et images de fond des captures pour les stores, téléchargées
# depuis TMDB au moment des captures (lancement à la main seulement, décision
# du propriétaire du 2026-11-29 ; CLAUDE.md). Jamais versionnées : elles
# remplacent, dans la copie de travail, les images inventées de
# tools/store-images. Un titre introuvable garde son image inventée.
# Avec le secret TMDB_API_KEY (clé v3 ou jeton v4, envoyé par hey-kit), on
# passe par l'API ; sans lui, par les pages du site, qui refuse vite la CI.
# Usage : store-posters.sh <dossier des images> [autres dossiers…]
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
list="$root/tools/store-images/tmdb.txt"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
agent="Mozilla/5.0 (X11; Linux x86_64) HeyWatchlist-captures"
key="${TMDB_API_KEY:-}"

# Écrit « titre<TAB>affiche<TAB>fond » ; code HTTP en échec.
lookup() {
  local kind="$1" id="$2" out="$work/page" code
  if [[ -n "$key" ]]; then
    local url="https://api.themoviedb.org/3/$kind/$id?language=fr-FR" auth=()
    if [[ "$key" == eyJ* ]]; then auth=(-H "Authorization: Bearer $key"); else url="$url&api_key=$key"; fi
    code="$(curl -sS --retry 3 ${auth[@]+"${auth[@]}"} -w '%{http_code}' "$url" -o "$out" || true)"
    [[ "$code" == 200 ]] || { echo "HTTP ${code:-0}"; return 1; }
    jq -r '[(.title // .name // ""), ((.poster_path // "") | ltrimstr("/")), ((.backdrop_path // "") | ltrimstr("/"))] | @tsv' "$out"
    return 0
  fi
  code="$(curl -sSL --retry 3 -A "$agent" -w '%{http_code}' \
    "https://www.themoviedb.org/$kind/$id?language=fr-FR" -o "$out" || true)"
  [[ "$code" == 200 ]] || { echo "HTTP ${code:-0}"; return 1; }
  local title poster backdrop
  title="$(grep -o '<meta property="og:title" content="[^"]*"' "$out" | head -1 | sed 's/.*content="//; s/"$//')"
  poster="$(grep -oE '<meta property="og:image" content="[^"]+\.jpg"' "$out" | head -1 | sed -E 's#.*/##; s/"$//')"
  [[ -n "$poster" ]] || poster="$(grep -oE '/t/p/w[0-9]+_and_h[0-9]+_bestv2/[A-Za-z0-9]+\.jpg' "$out" | head -1 | sed -E 's#.*/##')"
  backdrop="$(grep -oE '/t/p/w1920_and_h800_multi_faces/[A-Za-z0-9]+\.jpg' "$out" | head -1 | sed -E 's#.*/##')"
  printf '%s\t%s\t%s\n' "$title" "$poster" "$backdrop"
}

while read -r n kind id word; do
  [[ -z "$n" || "$n" == \#* ]] && continue
  if ! info="$(lookup "$kind" "$id")"; then
    echo "::warning::Image $n : TMDB illisible ($info), image inventée gardée."
    continue
  fi
  IFS=$'\t' read -r title poster backdrop <<<"$info"
  if [[ "$title" != *"$word"* ]]; then
    echo "::warning::Image $n : « $title » au lieu de « $word », image inventée gardée."
    continue
  fi
  if [[ -n "$poster" ]]; then
    curl -fsSL --retry 2 "https://image.tmdb.org/t/p/w500/$poster" -o "$work/poster-$n.jpg" || true
  fi
  if [[ -n "$backdrop" ]]; then
    curl -fsSL --retry 2 "https://image.tmdb.org/t/p/w1280/$backdrop" -o "$work/backdrop-$n.jpg" || true
  fi
  echo "Image $n : $title (affiche ${poster:-absente}, fond ${backdrop:-absent})"
  [[ -n "$key" ]] || sleep 5
done <"$list"

# Saisons de la série de la fiche (image 3) : son affiche.
for s in 1 2 3; do
  [[ -f "$work/poster-3.jpg" ]] && cp "$work/poster-3.jpg" "$work/poster-s$s.jpg"
done

shopt -s nullglob
for dir in "$@"; do
  for f in "$work"/*.jpg; do cp "$f" "$dir/"; done
done
