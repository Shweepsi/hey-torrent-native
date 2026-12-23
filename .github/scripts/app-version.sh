#!/usr/bin/env bash
# Écrit la version de l'app : [workspace.package] version du Cargo.toml racine.
# Compatible avec le bash 3.2 de macOS.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
version="$(sed -n '/^\[workspace\.package\]/,/^\[/s/^version *= *"\([0-9.]*\)".*/\1/p' "$root/Cargo.toml")"
if [[ -z "$version" ]]; then
  echo "Version introuvable dans Cargo.toml." >&2
  exit 1
fi
echo "$version"
