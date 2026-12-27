#!/usr/bin/env bash
# gta4b: host contract test of the bridge (no Android SDK required).
#
# Builds the stub engine library (libgta4iv_test.so) and the real bridge sources
# into a host binary, then runs the contract: dlopen/dlsym resolution of the
# engine's seven JNIEXPORT symbols, validation, option joining, switch files,
# stats window, pad/surface forwarding, partial shutdown.
#
# This is a contract test with a TEST library, clearly distinct from any test
# against the real engine (which stays PENDIENTE DE VALIDACION on device).
set -euo pipefail
cd "$(dirname "$0")"

OUT="build_host"
mkdir -p "$OUT"

# 1) Stub engine library: same seven symbol names as libgta4iv.so.
g++ -std=c++17 -O1 -Wall -Wextra -Werror -fPIC -shared \
    stub_engine_lib.cpp -o "$OUT/libgta4iv_test.so"

# 2) Bridge core for host (no GTA4B_ANDROID_JNI) + test runner.
g++ -std=c++17 -O1 -Wall -Wextra -Werror \
    host_contract_test.cpp ../gta4_bridge.cpp -I.. -ldl \
    -o "$OUT/host_contract_test"

# 3) Run from the build dir so dlopen("./libgta4iv_test.so") resolves.
cd "$OUT"
./host_contract_test
