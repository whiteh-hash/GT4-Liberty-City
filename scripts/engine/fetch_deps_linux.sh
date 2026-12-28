#!/usr/bin/env bash
# fetch_deps_linux.sh <LibertyDroid-dir> — trae TODAS las dependencias del motor en Linux,
# con los commits clavados de tools/fetch-deps.sh, mediante fetches shallow para ahorrar
# disco/ancho de banda. Incluye las restauraciones que el checkout shallow exige:
#   - archivos tracked de xenia-canary que un checkout parcial deja fuera (dxbc, fxaa, renderdoc),
#   - los pines de submódulos que el árbol necesita compilar (disruptorplus, aes_128, discord-rpc),
#   - el submódulo lib/linkernsbypass de libadrenotools,
#   - los submódulos de XenonRecomp (fmt, xxHash, libmspack, tiny-AES-c, simde, TinySHA1...).
# Excluye a propósito: DirectXShaderCompiler, SDL2 y los submódulos de sample de FidelityFX
# (el build de Android no los compila).
set -euo pipefail
ENG="${1:?uso: fetch_deps_linux.sh <LibertyDroid>}"
XENIA_REF=e6cd2e4
cd "$ENG"

echo "== xenia-canary @ $XENIA_REF (shallow) =="
if [ ! -f third_party/xenia-gpu/src/xenia/base/logging.cc ]; then
  mkdir -p third_party/xenia-gpu
  git -C third_party/xenia-gpu init -q
  git -C third_party/xenia-gpu remote add origin https://github.com/xenia-canary/xenia-canary.git
  git -C third_party/xenia-gpu fetch -q --depth 1 --no-tags origin "$XENIA_REF"
  git -C third_party/xenia-gpu checkout -q FETCH_HEAD
fi

echo "== submódulos selectivos de xenia (sin DXC/SDL2/samples de FidelityFX) =="
cd third_party/xenia-gpu
SUBS=$(git config -f .gitmodules --get-regexp '^submodule\..*\.path$' | awk '{print $2}' \
  | grep -v -E 'DirectXShaderCompiler|^third_party/SDL2$' || true)
git submodule update --init --depth 1 $SUBS || git submodule update --init $SUBS
cd ../..

echo "== archivos tracked que faltan tras el checkout shallow (pines leídos del ref) =="
raw() { mkdir -p "$(dirname "$1")"; curl -sfL -o "$1" \
  "https://raw.githubusercontent.com/xenia-canary/xenia-canary/$XENIA_REF/third_party/$1"; }
[ -f third_party/dxbc/DXBCChecksum.cpp ] || raw dxbc/DXBCChecksum.cpp
[ -f third_party/dxbc/DXBCChecksum.h ]   || raw dxbc/DXBCChecksum.h
[ -f third_party/fxaa/FXAA3_11.h ]       || raw fxaa/FXAA3_11.h
[ -f third_party/fxaa/LICENSE ]          || raw fxaa/LICENSE
[ -f third_party/renderdoc/renderdoc_app.h ] || raw renderdoc/renderdoc_app.h

echo "== pines de submódulos de xenia =="
sub() { # dir, url, sha
  [ -e "$1" ] && [ -n "$(ls -A "$1" 2>/dev/null)" ] && return
  rm -rf "$1"; mkdir -p "$1"
  git -C "$1" init -q; git -C "$1" remote add origin "$2"
  git -C "$1" fetch -q --depth 1 origin "$3"; git -C "$1" checkout -q FETCH_HEAD
  rm -rf "$1/.git"
}
sub third_party/disruptorplus https://github.com/xenia-canary/disruptorplus bf9c70c0cc92b6435f7edec75e12751ea37e5c2f
sub third_party/aes_128 https://github.com/openluopworld/aes_128 7e3ac3bb6b478187472b4ac6f1698eb203e8e90b
sub third_party/discord-rpc https://github.com/discordapp/discord-rpc 963aa9f3e5ce81a4682c6ca3d136cddda614db33

echo "== parche del port sobre xenia-gpu =="
git -C third_party/xenia-gpu apply --ignore-whitespace "$PWD/patches/xenia-gpu.patch"

echo "== XenonRecomp @ ddd128b + parche =="
if [ ! -f third_party/XenonRecomp/XenonUtils/ppc_context.h ]; then
  git clone -q https://github.com/hedge-dev/XenonRecomp.git third_party/XenonRecomp
  git -C third_party/XenonRecomp checkout -q ddd128b
  git -C third_party/XenonRecomp submodule update --init --depth 1
fi
git -C third_party/XenonRecomp apply --ignore-whitespace "$PWD/patches/XenonRecomp.patch" || true

echo "== deps pequeñas del runtime =="
small() { # dir, url, sha
  [ -e "$1/.git" ] && return
  git clone -q "$2" "$1"; git -C "$1" checkout -q "$3"
}
small third_party/o1heap https://github.com/pavel-kirienko/o1heap.git 388a73f
small third_party/unordered_dense https://github.com/martinus/unordered_dense.git 7c58a8b
small third_party/libadrenotools https://github.com/bylaws/libadrenotools.git 8fae8ce
# submódulo de libadrenotools (pin leído del árbol del propio clon)
if [ ! -f third_party/libadrenotools/lib/linkernsbypass/CMakeLists.txt ]; then
  LNSHA=$(git -C third_party/libadrenotools ls-tree HEAD lib/linkernsbypass | awk '{print $3}')
  rm -rf third_party/libadrenotools/lib/linkernsbypass
  mkdir -p third_party/libadrenotools/lib/linkernsbypass
  git -C third_party/libadrenotools/lib/linkernsbypass init -q
  git -C third_party/libadrenotools/lib/linkernsbypass remote add origin https://github.com/bylaws/liblinkernsbypass.git
  git -C third_party/libadrenotools/lib/linkernsbypass fetch -q --depth 1 origin "$LNSHA"
  git -C third_party/libadrenotools/lib/linkernsbypass checkout -q FETCH_HEAD
fi

echo "== rexglue/thirdparty (11 deps) =="
T=third_party/rexglue/thirdparty
small $T/XenosRecomp https://github.com/sonicnext-dev/XenosRecomp.git fb32631ee3
small $T/cli11 https://github.com/CLIUtils/CLI11 bfffd37e1f
small $T/dxc-bin https://github.com/renderbag/dxc-bin.git 737ac9f51c
small $T/simde https://github.com/simd-everywhere/simde.git 71fd833d96
small $T/smol-v https://github.com/aras-p/smol-v 9dd54c379a
small $T/spdlog https://github.com/gabime/spdlog.git 79524ddd08
small $T/spirv-headers https://github.com/KhronosGroup/SPIRV-Headers.git 04f10f650d
small $T/tomlplusplus https://github.com/marzer/tomlplusplus.git 30172438ce
small $T/volk https://github.com/zeux/volk.git 0b17a763ba
small $T/vulkan-headers https://github.com/KhronosGroup/Vulkan-Headers.git 49f1a381e2
small $T/zstd https://github.com/facebook/zstd.git f7a8bb1263

echo "[fetch_deps] completo"
