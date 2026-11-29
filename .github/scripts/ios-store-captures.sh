#!/usr/bin/env bash
# Captures des fiches App Store sur le plus récent iPhone 6,9 pouces (« Pro
# Max ») : lance StoreScreenshotTests, prend chaque capture du simulateur
# quand un test pose son repère `<nom>.ready`, puis écrit chaque capture dans
# le journal (JPEG pleine taille en base64, entre deux repères). Lancé depuis
# ios/, après `xcodegen generate`, par la CI iOS à la main.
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

xcrun simctl boot "$udid" 2>/dev/null || true
xcrun simctl bootstatus "$udid" -b
# Barre d'état propre : 9:41, réseau et batterie pleins.
xcrun simctl status_bar "$udid" override --time 9:41 --dataNetwork wifi --wifiMode active --wifiBars 3 \
  --cellularMode active --cellularBars 4 --batteryState charged --batteryLevel 100

# Une première capture jetée : la première de simctl peut prendre plusieurs
# dizaines de secondes, et le test passerait alors au repli.
xcrun simctl io "$udid" screenshot "$dir/chauffe.png" >/dev/null
rm -f "$dir/chauffe.png"

# Prend la capture dès qu'un test la demande.
(
  while true; do
    for ready in "$dir"/*.ready; do
      [[ -e "$ready" ]] || continue
      xcrun simctl io "$udid" screenshot "${ready%.ready}.png" >/dev/null
      rm -f "$ready"
    done
    sleep 0.5
  done
) &
watcher=$!
trap 'kill "$watcher" 2>/dev/null || true' EXIT

xcodebuild test \
  -project HeyWatchlist.xcodeproj \
  -scheme HeyWatchlist \
  -destination "platform=iOS Simulator,id=$udid" \
  -only-testing:HeyWatchlistTests/StoreScreenshotTests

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
