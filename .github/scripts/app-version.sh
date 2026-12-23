#!/usr/bin/env bash
# Écrit la version à publier : l'argument s'il n'est pas vide, sinon
# [workspace.package] version du Cargo.toml racine.
# Usage : app-version.sh [VERSION]
# Compatible avec le bash 3.2 de macOS.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
version="${1:-}"
if [[ -z "$version" ]]; then
  version="$(sed -n '/^\[workspace\.package\]/,/^\[/s/^version *= *"\([0-9.]*\)".*/\1/p' "$root/Cargo.toml")"
fi
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Version illisible ou introuvable (attendu : 0.35.1)." >&2
  exit 1
fi
echo "$version"
