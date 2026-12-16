#!/usr/bin/env bash
# Rebuilds the single-file sandbox and publishes it to the gh-pages branch (GitHub Pages).
set -euo pipefail
cd "$(dirname "$0")"
REV=$(git rev-parse --short HEAD)
VITE_BUILD="pages-$REV" npm run build:single >/dev/null
TMP=$(mktemp -d)
git -C .. fetch -q origin gh-pages
git -C .. worktree add -q "$TMP" origin/gh-pages --detach
cp dist-single/index.html "$TMP/index.html"
touch "$TMP/.nojekyll"
git -C "$TMP" add -A
git -C "$TMP" commit -qm "Sandbox build $REV (placeholder content only)" || echo "nothing changed"
git -C "$TMP" push -q origin HEAD:gh-pages
git -C .. worktree remove --force "$TMP"
echo "published $REV"
