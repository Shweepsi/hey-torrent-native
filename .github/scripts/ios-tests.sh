#!/usr/bin/env bash
# Tests de l'app iPhone sur simulateur, sans fastlane. Lancé depuis ios/, après
# `xcodegen generate`, par la CI iOS sur les pull requests.
#
# Pour gagner du temps (mesuré le 2026-12-01, 13 minutes par PR avec fastlane) :
#   - la compilation des tests vise un simulateur générique : elle ne dépend
#     d'aucun appareil et démarre tout de suite ;
#   - le simulateur démarre pendant ce temps, en arrière-plan ;
#   - pas de `xcodebuild -showBuildSettings` (fastlane) en plus ;
#   - pas de couverture de code (personne ne la lit).
#
# Variable facultative : IOS_TEST_DEVICE, nom du simulateur (défaut : l'iPhone
# ordinaire le plus récent de l'image).
set -euo pipefail

derived="build/DerivedData"
results="build/test-results/HeyWatchlist.xcresult"

# Un iPhone ordinaire (« iPhone 18 », « iPhone 18 Pro ») du runtime le plus
# récent : les modèles inhabituels de l'image (pliable, Air…) lancent mal
# l'app hôte. À numéro égal, le modèle de base.
IFS=$'\t' read -r name udid < <(
  xcrun simctl list devices available -j | jq -r --arg wanted "${IOS_TEST_DEVICE:-}" '
    [.devices | to_entries[] | select(.key | test("iOS")) | .key as $rt
      | .value[]
      | select(if $wanted == "" then (.name | test("^iPhone [0-9]+( Pro)?$")) else .name == $wanted end)
      | {rt: $rt, name, udid,
         n: ((.name | [scan("[0-9]+")] | first) // "0" | tonumber),
         base: (if (.name | test("Pro")) then 0 else 1 end)}]
    | sort_by(.rt, .n, .base) | last | "\(.name)\t\(.udid)"'
)
if [[ -z "${udid:-}" || "$udid" == "null" ]]; then
  echo "::error::Aucun simulateur iPhone disponible : définir IOS_TEST_DEVICE." >&2
  exit 1
fi
echo "Simulateur des tests : $name"

# Simulateur éteint en sortie : laissé allumé, la fin du job attendait jusqu'à
# 4 minutes de plus.
trap 'xcrun simctl shutdown "$udid" >/dev/null 2>&1 || true' EXIT

# Démarrage en arrière-plan ; son journal est affiché à la fin de l'attente.
boot_log="$(mktemp)"
xcrun simctl bootstatus "$udid" -b >"$boot_log" 2>&1 &
boot_pid=$!

echo "==> Compilation des tests (simulateur générique)"
xcodebuild build-for-testing \
  -project HeyWatchlist.xcodeproj \
  -scheme HeyWatchlist \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath "$derived" \
  -enableCodeCoverage NO

echo "==> Attente du simulateur"
if ! wait "$boot_pid"; then
  cat "$boot_log" >&2
  echo "::error::Le simulateur n'a pas démarré." >&2
  exit 1
fi
tail -n 3 "$boot_log"

echo "==> Tests"
rm -rf "$results"
xcodebuild test-without-building \
  -project HeyWatchlist.xcodeproj \
  -scheme HeyWatchlist \
  -destination "platform=iOS Simulator,id=$udid" \
  -derivedDataPath "$derived" \
  -resultBundlePath "$results" \
  -enableCodeCoverage NO
