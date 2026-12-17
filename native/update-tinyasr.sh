#!/usr/bin/env bash
# Re-vendors tinyasr at a given commit: ./native/update-tinyasr.sh <commit>
# Afterwards update SOURCE_COMMIT and every SHA-256 / size in app/src/main/java/ir/tipstopnetwork/tipvoice/engine/ModelPacks.kt.
set -euo pipefail
commit="${1:?usage: update-tinyasr.sh <commit>}"
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
git clone --quiet --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr.git "$tmp/tinyasr"
git -C "$tmp/tinyasr" checkout --quiet "$commit" -- Cargo.toml LICENSE README.md include src
rm -rf "$here/tinyasr/src" "$here/tinyasr/include"
cp -r "$tmp/tinyasr/"{Cargo.toml,LICENSE,README.md,include,src} "$here/tinyasr/"
(cd "$here/tinyasr" && cargo generate-lockfile --offline)
echo "Vendored tinyasr $commit. Now update ModelPacks.kt (SOURCE_COMMIT, sizes, SHA-256)."
