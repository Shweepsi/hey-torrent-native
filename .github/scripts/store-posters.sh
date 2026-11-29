#!/usr/bin/env bash
# Vraies affiches et images de fond des captures pour les stores, téléchargées
# depuis TMDB au moment des captures (lancement à la main seulement, décision
# du propriétaire du 2026-11-29 ; CLAUDE.md). Jamais versionnées : elles
# remplacent, dans la copie de travail, les images inventées de
# tools/store-images. Un titre introuvable garde son image inventée.
# Usage : store-posters.sh <dossier des images> [autres dossiers…]
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
list="$root/tools/store-images/tmdb.txt"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
agent="Mozilla/5.0 (X11; Linux x86_64) HeyWatchlist-captures"

while read -r n kind id word; do
  [[ -z "$n" || "$n" == \#* ]] && continue
  page="$work/page.html"
  # Le site limite les requêtes rapprochées : nouvelles tentatives espacées.
  code="$(curl -sSL --retry 4 --retry-delay 15 --retry-all-errors -A "$agent" \
    -w '%{http_code}' "https://www.themoviedb.org/$kind/$id?language=fr-FR" -o "$page" || true)"
  if [[ "$code" != 200 ]]; then
    echo "::warning::Image $n : page TMDB illisible (HTTP ${code:-aucune réponse}), image inventée gardée."
    sleep 10
    continue
  fi
  title="$(grep -o '<meta property="og:title" content="[^"]*"' "$page" | head -1 | sed 's/.*content="//; s/"$//')"
  if [[ "$title" != *"$word"* ]]; then
    echo "::warning::Image $n : « $title » au lieu de « $word », image inventée gardée."
    continue
  fi
  # Affiche : celle de og:image, sinon la première grande affiche de la page.
  poster="$(grep -oE '<meta property="og:image" content="[^"]+\.jpg"' "$page" | head -1 | sed -E 's#.*/##; s/"$//')"
  [[ -n "$poster" ]] || poster="$(grep -oE '/t/p/w[0-9]+_and_h[0-9]+_bestv2/[A-Za-z0-9]+\.jpg' "$page" | head -1 | sed -E 's#.*/##')"
  backdrop="$(grep -oE '/t/p/w1920_and_h800_multi_faces/[A-Za-z0-9]+\.jpg' "$page" | head -1 | sed -E 's#.*/##')"
  if [[ -n "$poster" ]]; then
    curl -fsSL --retry 2 "https://image.tmdb.org/t/p/w500/$poster" -o "$work/poster-$n.jpg" || true
  fi
  if [[ -n "$backdrop" ]]; then
    curl -fsSL --retry 2 "https://image.tmdb.org/t/p/w1280/$backdrop" -o "$work/backdrop-$n.jpg" || true
  fi
  echo "Image $n : $title (affiche ${poster:-absente}, fond ${backdrop:-absent})"
  sleep 5
done <"$list"

# Saisons de la série de la fiche (image 3) : son affiche.
for s in 1 2 3; do
  [[ -f "$work/poster-3.jpg" ]] && cp "$work/poster-3.jpg" "$work/poster-s$s.jpg"
done

shopt -s nullglob
for dir in "$@"; do
  for f in "$work"/*.jpg; do cp "$f" "$dir/"; done
done
