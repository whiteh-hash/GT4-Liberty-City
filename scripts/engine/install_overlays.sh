#!/usr/bin/env bash
# Installs the build-completion overlay for LibertyDroid's missing rex/ppc headers
# into <LibertyDroid>/third_party/rexglue/include/rex/ppc/. Local build files only;
# the upstream repository intentionally omits these (uncommitted author tree).
set -euo pipefail
ENG="${1:?ruta LibertyDroid}"
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="$ENG/third_party/rexglue/include/rex/ppc"
mkdir -p "$DEST"
cp "$HERE/overlays/rex_ppc/"*.h "$DEST/"
ls -la "$DEST"
