#!/usr/bin/env bash
# Compila el motor LibertyDroid para Android ARM64 (GTA4_IV=ON) en Linux, replicando
# tools/build-android.sh del motor sin sus dependencias de Windows.
#
# Precondiciones (una sola vez, ver docs/engine/BUILD_ARM64_LOCAL.md):
#   - C-5 codegen hecho: ppc_iv/ generado por XenonRecomp ddd128b + patches (scripts/engine/
#     build_codegen_linux.sh). La carpeta ppc_iv/ es material derivado del juego: solo local.
#   - third_party/rexglue/LibertyRecompLib copiado del upstream vaduur/LibertyRecompAndroid
#     (trae aes_key.bin de 32 bytes: la clave RPF AES que el instalador usa en staging).
#   - Deps: xenia-canary e6cd2e4 (patch xenia-gpu.patch), XenonRecomp ddd128b (patch),
#     o1heap, unordered_dense, libadrenotools (+submódulo lib/linkernsbypass), y los 11 deps
#     de rexglue/thirdparty. En Linux el script usa fetches shallow con los commits clavados.
#   - DXC con backend SPIR-V (el dxc-linux de renderbag/dxc-bin segfaulta con -spirv;
#     se usa el build oficial de microsoft/DirectXShaderCompiler v1.10.2611).
#
# Uso: tools/build-engine-linux.sh <ruta-a-LibertyDroid> <ruta-a-NDK> <ruta-a-SDK> [jobs]
set -euo pipefail
ENG="${1:?ruta LibertyDroid}"
NDK="${2:?ruta NDK 27.2.12479018}"
SDK="${3:?ruta Android SDK}"
JOBS="${4:-2}"
PY="${PY:-python3}"

CM="${CMAKE_BIN:-$SDK/cmake/3.31.6/bin}"   # CMAKE_BIN=cmake si el cmake del sistema es >= 3.20
if [ -d "$CM" ]; then CMAKE="$CM/cmake"; NINJABIN="${NINJA_BIN:-$CM/ninja}"; else CMAKE="$CM"; NINJABIN="${NINJA_BIN:-ninja}"; fi
BUILD="$ENG/build/arm64-iv"

# gen_iv_sources.py se ejecuta por CMake vía "py -3"; py apunta a python3 en Linux.
# El wrapper va a $TMPDIR (nunca dentro del árbol del repo, para no ensuciar el checkout).
PYBIN="${TMPDIR:-/tmp}/gta4pybin"
export PATH="$PYBIN:$PATH"
mkdir -p "$PYBIN"
printf '#!/bin/sh\n[ "$1" = "-3" ] && shift\nexec %s "$@"\n' "$PY" > "$PYBIN/py"
chmod +x "$PYBIN/py"

# Stubs: el repo ya trae runtime/kernel/stubs_generated.cpp generado por el autor
# (el upstream no publica analysis/runtime-imports.txt, que tools/gen_stubs.py requiere).
# Si el archivo no existe, hay que generar la lista de imports del XEX antes de compilar.
if [ ! -f "$ENG/runtime/kernel/stubs_generated.cpp" ]; then
  echo "FALTA runtime/kernel/stubs_generated.cpp (ver docs)" >&2; exit 1
fi

# 1) Shaders SPIR-V de xenia con las shader-tools del NDK (glslc/spirv-opt/spirv-dis).
#    El script del motor hardcodea windows-x86_64: parche mínimo local (no se publica).
#    Además su fallback de NDK usa os.path.join(os.environ["LOCALAPPDATA"], ...) como
#    default de os.environ.get: ese argumento se evalúa SIEMPRE (KeyError en Linux aunque
#    ANDROID_NDK esté definida), así que la línea se sustituye por la lectura directa.
sed -i 's|shader-tools", "windows-x86_64|shader-tools", "linux-x86_64|; s|glslc.exe|glslc|; s|spirv-opt.exe|spirv-opt|; s|spirv-dis.exe|spirv-dis|; s|NDK = os.environ.get("ANDROID_NDK", .*|NDK = os.environ["ANDROID_NDK"]|' "$ENG/tools/build-xenia-shaders.py"
ANDROID_NDK="$NDK" "$PY" "$ENG/tools/build-xenia-shaders.py"

# 2) DXC oficial (SPIR-V) para la cache de shader overrides del renderer.
DXC_ROOT="${DXC_ROOT:?ruta del build oficial de DXC (bin/dxc + lib)}"
"$PY" "$ENG/tools/gta4_shader_override_compiler.py" \
  --manifest "$ENG/third_party/rexglue/LibertyRecompLib/shader_overrides/manifest.json" \
  --source-root "$ENG/third_party/rexglue/LibertyRecompLib/shader_overrides" \
  --output "$ENG/rexglue_glue/shader_override_cache.cpp" \
  --dxc "$DXC_ROOT/bin/dxc" --dxc-library-path "$DXC_ROOT/lib" \
  --glslang-validator "${GLSLANG_VALIDATOR:-glslangValidator}" \
  --spirv-val "$NDK/shader-tools/linux-x86_64/spirv-val"

# 3) Configure + build (target gta4app = libgta4.so; API 29 por ELF TLS).
# simde se pasa GLOBAL: los targets rex de rexglue.cmake no lo llevan en sus includes
# y el contexto PPC (XenonUtils) lo necesita en todas las unidades que lo tocan.
SIMDE="$ENG/third_party/XenonRecomp/thirdparty/simde"
"$CMAKE" -S "$ENG" -B "$BUILD" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJABIN" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release -DGTA4_SNAPDRAGON=OFF -DGTA4_IV=ON \
  -DCMAKE_CXX_FLAGS="-I$SIMDE"
"$CMAKE" --build "$BUILD" -j "$JOBS" --target gta4app

# 4) Artefacto: libgta4.so -> strip -> libgta4iv.so (mismo nombre que dlopen del bridge).
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
OUT="$ENG/build/artifacts"
mkdir -p "$OUT"
"$STRIP" --strip-debug -o "$OUT/libgta4iv.so" "$BUILD/libgta4.so"
file "$OUT/libgta4iv.so"
echo "OK: $OUT/libgta4iv.so"
