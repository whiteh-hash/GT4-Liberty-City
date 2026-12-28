#!/usr/bin/env bash
# stage_libs_ci.sh <build-arm64-iv> <jniLibs-dest> <turnip-so> — prepara las bibliotecas
# nativas del APK: libgta4.so del motor (strip) -> libgta4iv.so, las 4 hooks de
# libadrenotools y el blob Turnip elegido (para Adreno 6xx del S20 FE 5G: la variante
# a6xx v24.1.0-R18; las builds nuevas de AdrenoToolsDrivers son solo a7xx).
# El bridge (libgta4bridge.so) lo compila Gradle; no pasa por aquí.
# Nada de lo que aquí se copia se commitea: libgta4iv.so es material derivado del juego.
set -euo pipefail
BUILD="${1:?build dir}"
DEST="${2:?jniLibs dest}"
TURNIP="${3:?ruta al .so de Turnip}"
STRIP="${NDKSTRIP:-llvm-strip}"

SO="$BUILD/libgta4.so"
[ -f "$SO" ] || { echo "FALTA $SO" >&2; exit 1; }
mkdir -p "$DEST"
"$STRIP" --strip-debug -o "$DEST/libgta4iv.so" "$SO"
HOOKS="$BUILD/third_party/libadrenotools/src/hook"
for hook in hook_impl main_hook file_redirect_hook gsl_alloc_hook; do
  [ -f "$HOOKS/lib$hook.so" ] || { echo "FALTA $HOOKS/lib$hook.so" >&2; exit 1; }
  "$STRIP" --strip-debug -o "$DEST/lib$hook.so" "$HOOKS/lib$hook.so"
done
cp "$TURNIP" "$DEST/libvulkan_turnip.so"

echo "== staged en $DEST =="
ls -la "$DEST"
file "$DEST/libgta4iv.so"
