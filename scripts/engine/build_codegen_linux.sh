#!/usr/bin/env bash
# build_codegen_linux.sh — reproducir la etapa de codegen (ppc_iv) del motor LibertyDroid
# en Linux con el XEX base del usuario. Probada en esta sesión (2026-12-28):
# 222 archivos / 170 MB / ~56.000 funciones / 0 avisos / hand edits 3/3.
#
# La etapa de codegen NO necesita TU8 ni clave AES (config/gta4iv.toml:1 «no TU»;
# XenonRecomp solo lee el XEX). Los RPF/clave solo se usan al INSTALAR en el dispositivo.
#
# Uso: bash build_codegen_linux.sh <ruta/default.xex> [dir_salida]
#   1) clona hedge-dev/XenonRecomp en el commit clavado por LibertyDroid (fetch-deps.sh: ddd128b)
#   2) aplica patches/XenonRecomp.patch del motor
#   3) aplica los 2 fixes cosméticos para g++ (agregados anónimos con be<>, MSVC-only)
#   4) compila el binario y ejecuta el codegen con la config oficial del motor
#      (config/gta4iv.toml + gta4iv_switch_tables.toml del repo LibertyDroid)
#   5) aplica tools/ppc_hand_edits.js (3 guardas anti-null-pool, sub_827EE370)
#
# Requisitos: git, cmake (>=3.20), g++ (C++17), python3, node.
set -euo pipefail

XEX_PATH=$(readlink -f "${1:?uso: build_codegen_linux.sh <default.xex> [dir_salida]}")
OUT_BASE=$(readlink -f "${2:-$(pwd)/codegen-run}")
# En CI el árbol del motor vive fuera del repo: LIBERTYDROID_DIR lo apunta.
LIBERTYDROID=$(readlink -f "${LIBERTYDROID_DIR:-$(dirname "$0")/../../thirdparty/LibertyDroid}")
WORK=$(mktemp -d "${TMPDIR:-/tmp}/gta4_codegen_XXXX")
mkdir -p "$OUT_BASE"

echo "== 1. Clonar XenonRecomp @ ddd128b + parche del motor =="
git clone --quiet https://github.com/hedge-dev/XenonRecomp.git "$WORK/XenonRecomp"
git -C "$WORK/XenonRecomp" checkout --quiet ddd128b
git -C "$WORK/XenonRecomp" submodule update --init --recursive
git -C "$WORK/XenonRecomp" apply --ignore-whitespace "$LIBERTYDROID/patches/XenonRecomp.patch"

echo "== 2. Fixes cosméticos g++ (agregados anónimos: be<> tiene ctor; código muerto sin uso) =="
sed -i 's|            be<uint32_t> Error;|            uint32_t Error;|; s|            be<uint32_t> Length;|            uint32_t Length;|' "$WORK/XenonRecomp/XenonUtils/xbox.h"
sed -i 's|        be<uint16_t> u16;|        uint16_t u16;|' "$WORK/XenonRecomp/XenonUtils/xdbf.h"

echo "== 3. Compilar XenonRecomp =="
cmake -S "$WORK/XenonRecomp" -B "$WORK/XenonRecomp/build" -DCMAKE_BUILD_TYPE=Release
cmake --build "$WORK/XenonRecomp/build" -j "$(nproc)" --target XenonRecomp
XENONRECOMP="$WORK/XenonRecomp/build/XenonRecomp/XenonRecomp"

echo "== 4. Config local (rutas RELATIVAS al dir del toml — XenonRecomp las concatena a su dirname) =="
mkdir -p "$OUT_BASE/ppc_iv"   # CRÍTICO: sin el dir de salida, fwrite(NULL) segfaulta
cat > "$OUT_BASE/gta4iv_local.toml" <<EOF
$(sed -e "s|\"gta4iv_switch_tables.toml\"|\"$LIBERTYDROID/config/gta4iv_switch_tables.toml\"|" \
       -e 's|^file_path = .*|file_path = "'"$XEX_PATH"'"|' \
       -e 's|^out_directory_path = .*|out_directory_path = "ppc_iv"|' \
       "$LIBERTYDROID/config/gta4iv.toml" | tail -n +2)
EOF
# file_path/out_directory_path deben ser relativos al directorio del TOML:
XEX_REL=$(python3 -c "import os; print(os.path.relpath('$XEX_PATH', '$OUT_BASE'))")
sed -i "s|^file_path = .*|file_path = \"$XEX_REL\"|" "$OUT_BASE/gta4iv_local.toml"
# switch_table_file_path TAMBIÉN: recompiler_config.cpp:74 lo abre como
# directoryPath + switchTableFilePath (concatenación de strings).
SW_REL=$(python3 -c "import os; print(os.path.relpath('$LIBERTYDROID/config/gta4iv_switch_tables.toml', '$OUT_BASE'))")
sed -i "s|^switch_table_file_path = .*|switch_table_file_path = \"$SW_REL\"|" "$OUT_BASE/gta4iv_local.toml"

echo "== 5. Codegen (XEX base, sin TU) =="
"$XENONRECOMP" "$OUT_BASE/gta4iv_local.toml" "$WORK/XenonRecomp/XenonUtils/ppc_context.h" \
    2>&1 | tee "$OUT_BASE/xenonrecomp.log" | tail -2

echo "== 6. Hand edits oficiales (3 guardas anti-null-pool) =="
node "$LIBERTYDROID/tools/ppc_hand_edits.js" "$OUT_BASE/ppc_iv" sub_827EE370

echo "== Resultado =="
echo "ppc_iv: $(find "$OUT_BASE/ppc_iv" -name '*.cpp' -o -name '*.h' | wc -l) archivos, $(du -sh "$OUT_BASE/ppc_iv" | cut -f1)"
echo "Avisos (deben ser 0): $(grep -c 'Unrecognized instruction\|Unable to decode\|zero-size' "$OUT_BASE/xenonrecomp.log" || true)"
echo "pIV generado en: $OUT_BASE/ppc_iv"
