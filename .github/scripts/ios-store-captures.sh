#!/usr/bin/env bash
# Captures des fiches App Store sur le plus récent iPhone 6,9 pouces (« Pro
# Max ») : lance StoreScreenshotTests, qui dessine la fenêtre de l'app (sans
# barre d'état), puis écrit chaque capture dans le journal (JPEG pleine taille
# en base64, entre deux repères). Lancé depuis ios/, après `xcodegen
# generate`, par la CI iOS à la main.
set -euo pipefail

dir="${TEST_RUNNER_STORE_CAPTURES_DIR:?TEST_RUNNER_STORE_CAPTURES_DIR manquant}"
mkdir -p "$dir"

IFS=$'\t' read -r name udid < <(
  xcrun simctl list devices available -j | jq -r '
    [.devices | to_entries[] | select(.key | test("iOS")) | .key as $rt
      | .value[] | select(.name | test("^iPhone [0-9]+ Pro Max$"))
      | {rt: $rt, name, udid, n: (.name | capture("(?<n>[0-9]+)").n | tonumber)}]
    | sort_by(.rt, .n) | last | "\(.name)\t\(.udid)"'
)
[[ -n "${udid:-}" && "$udid" != "null" ]] || { echo "Aucun iPhone Pro Max disponible." >&2; exit 1; }
echo "Simulateur des captures : $name"

# Vraies affiches (TMDB), copiées avant la compilation des tests.
bash ../.github/scripts/store-posters.sh HeyWatchlistTests/StoreImages

xcrun simctl boot "$udid" 2>/dev/null || true
xcrun simctl bootstatus "$udid" -b

captures() {
  xcodebuild test \
    -project HeyWatchlist.xcodeproj \
    -scheme HeyWatchlist \
    -destination "platform=iOS Simulator,id=$udid" \
    -only-testing:HeyWatchlistTests/StoreScreenshotTests
}

# Le service du simulateur tombe parfois au lancement du test (« Mach error
# -308 ») : une seconde tentative, simulateur redémarré.
if ! captures; then
  echo "::warning::Captures App Store : échec du lancement, seconde tentative."
  xcrun simctl shutdown "$udid" 2>/dev/null || true
  xcrun simctl boot "$udid"
  xcrun simctl bootstatus "$udid" -b
  captures
fi

shopt -s nullglob
for f in "$dir"/*.png; do
  base="$(basename "$f" .png)"
  sips -s format jpeg -s formatOptions 92 "$f" --out "$dir/$base.jpg" >/dev/null
  sips -g pixelWidth -g pixelHeight "$f"
  echo "=== capture $base ==="
  base64 -i "$dir/$base.jpg" | tr -d '\n'
  echo
  echo "=== fin ==="
done
