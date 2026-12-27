# gta4b: builds the launcher-side bridge as a native library for the APK.
#
# - Only arm64-v8a is packaged (the engine ships arm64-v8a exclusively; see
#   INTEGRATION_FEASIBILITY.md R9).
# - The engine library itself (libgta4iv.so) is NOT built here and NOT required to
#   compile: the bridge resolves it with dlopen at runtime, so CI can build and
#   test the launcher + bridge without the user's ISO.
# - GTA4B_ANDROID_JNI switches the bridge's three JNI-only call shapes to real JNI.
#   The host contract test (bridge/tests) builds the same file without it.
cmake_minimum_required(VERSION 3.22.1)
project(gta4bridge LANGUAGES CXX)

set(GTA4B_CXX_STANDARD cxx_std_17)

add_library(gta4bridge SHARED
    gta4_bridge.cpp
    gta4_bridge_jni.cpp
)

target_include_directories(gta4bridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_features(gta4bridge PRIVATE ${GTA4B_CXX_STANDARD})
target_compile_definitions(gta4bridge PRIVATE GTA4B_ANDROID_JNI)
target_compile_options(gta4bridge PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
# Only JNI_OnLoad stays exported; everything else binds through RegisterNatives.
set_target_properties(gta4bridge PROPERTIES
    CXX_EXTENSIONS OFF
    LINK_FLAGS "-Wl,--exclude-libs,ALL"
)

find_library(log-lib log)
target_link_libraries(gta4bridge ${log-lib} dl)
