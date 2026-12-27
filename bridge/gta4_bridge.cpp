// gta4b: implementation of the ABI v1 bridge (see gta4_bridge.h).
//
// Two compile modes, both from this single file:
// - Android (GTA4B_ANDROID_JNI defined by bridge/CMakeLists.txt): JNI calls into the
//   engine (NewStringUTF, GetFloatArrayRegion, GetStringUTFChars) are real; the JNI
//   adapter (gta4_bridge_jni.cpp) sets the calling thread's JNIEnv with
//   gta4b_set_jni_env before every entry point.
// - Host test (GTA4B_HOST, bridge/tests/run_host_tests.sh): the same validation,
//   option-joining, switch-writing, stats-window and symbol-resolution logic runs
//   against a stub engine library (bridge/tests/stub_engine_lib.cpp) that implements
//   the exact same symbol names. The three JNI-only call shapes are isolated below.
//
// No engine file is modified; the engine is resolved at runtime with dlopen/dlsym.

#include "gta4_bridge.h"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <string>
#include <vector>

// dlopen/dlsym/fsync are POSIX: same headers on Android (bionic) and host tests.
#include <dlfcn.h>
#include <unistd.h>

#if defined(GTA4B_ANDROID_JNI)
#include <jni.h>
#include <android/log.h>
#define GTA4B_LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, "gta4b", __VA_ARGS__)
#else
#define GTA4B_LOGD(...) ((void)0)
#endif

// C-4 (B4): bounded quiescence verification after freeze. First probe resets
// the engine's since-last-call window (discarded); the following probes must
// report zero frames.
static const int GTA4B_QUIESCENCE_PROBES = 4;
static const int GTA4B_QUIESCENCE_INTERVAL_MS = 100;

namespace {

// ---------------------------------------------------------------------------
// Engine entry points, exactly as exported by libgta4iv.so (JNIEXPORT, extern "C").
// Signatures mirror the JNI declarations in android/src/com/gta4port/MainActivity.java:54-63.
// ---------------------------------------------------------------------------
using FnStart = void (*)(void* env, void* clazz, const void* game_dir, const void* save_dir,
                         const void* options);
using FnStatus = void* (*)(void* env, void* clazz);
using FnFrameCounter = void* (*)(void* env, void* clazz);
using FnSetSurface = void (*)(void* env, void* clazz, void* surface);
using FnSetPad = void (*)(void* env, void* clazz, int buttons, int lt, int rt, int lx, int ly,
                          int rx, int ry);
using FnSetFlag = void (*)(void* env, void* clazz, unsigned char value);

struct EngineSymbols {
  void* lib_handle = nullptr;
  FnStart start = nullptr;
  FnStatus status = nullptr;
  FnFrameCounter frame_counter = nullptr;
  FnSetSurface set_surface = nullptr;
  FnSetPad set_pad = nullptr;
  FnSetFlag set_focus = nullptr;
  FnSetFlag set_background = nullptr;
};

constexpr int kMaxOptions = 64;
constexpr int kMaxOptionName = 64;
constexpr int kMaxOptionValue = 256;
constexpr size_t kMaxSwitchValue = 15;  // engine fgets buffer is 16 chars incl. NUL
constexpr size_t kStatsWindow = 240;    // 2 minutes at the 500 ms launcher cadence

const char* const kKnownSwitches[] = {
    "frame_limit", "pacing_mode", "density", "draw_distance", "fog",
    "draw_distance_auto", "draw_distance_min", "shadow_min", "shadow_size",
    "shadow_range", "shadows", "shadow_cascades", "shadow_warp", "shadow_hold",
    "fps_guard", "thermal_ceiling", "audio_mix", "reuse_lighting", "store_none",
    "batch_barriers", "batch_detile", "early_tests", "quality",
};
constexpr size_t kKnownSwitchCount = sizeof(kKnownSwitches) / sizeof(kKnownSwitches[0]);

// Native frame limits (rexglue_glue/eflc/gta4_frame_limiter.h:10-13). Anything else
// would be coerced to 0 = unlimited by the limiter itself (lines 62-65), which the
// launcher must never write silently.
const char* const kFrameLimits[] = {"0", "30", "40", "60", "120"};

bool IsKnownSwitch(const std::string& key) {
  for (size_t i = 0; i < kKnownSwitchCount; ++i)
    if (key == kKnownSwitches[i]) return true;
  return false;
}

bool IsFrameLimit(const std::string& value) {
  for (const char* limit : kFrameLimits)
    if (value == limit) return true;
  return false;
}

// Engine switch parser contract (rexglue_glue/graphics.cpp:240-260): first char in
// [0-9a-z] for numeric/string values, or a single 0/1/A/B for boolean switches;
// content is trimmed of " \r\n" and at most 15 chars survive the 16-byte fgets.
bool IsSwitchValueValid(const std::string& value) {
  if (value.empty() || value.size() > kMaxSwitchValue) return false;
  const unsigned char first = static_cast<unsigned char>(value[0]);
  const bool boolean_form = value.size() == 1 && (first == '0' || first == '1' ||
                                                  first == 'A' || first == 'B');
  if (boolean_form) return true;
  if (!(std::isdigit(first) || (first >= 'a' && first <= 'z'))) return false;
  for (char c : value)
    if (!(std::isdigit(static_cast<unsigned char>(c)) ||
          (c >= 'a' && c <= 'z') || c == '.'))
      return false;
  return true;
}

std::mutex g_mutex;
EngineSymbols g_symbols;
std::string g_game_lib_name = "libgta4iv.so";
std::string g_save_dir;
std::string g_switch_dir;  // parent of the save dir, resolved without a literal "/.."
bool g_started = false;

// The engine reads switches from "save_dir/../" (graphics.cpp:417). A literal
// "/../" suffix makes fopen fail with ENOENT while the save dir itself does not
// exist yet, so the parent is resolved by trimming the last path component.
std::string ParentDirectory(const std::string& path) {
  const size_t slash = path.find_last_of('/');
  if (slash == std::string::npos) return ".";
  if (slash == 0) return "/";
  return path.substr(0, slash);
}

// Frame-stats window (guarded by g_mutex).
struct StatsWindow {
  float fps = 0.0f;
  float longest_ms = 0.0f;
  std::vector<float> longest_samples;
} g_stats;

int64_t NowMillis() {
  struct timespec ts{};
  clock_gettime(CLOCK_REALTIME, &ts);
  return static_cast<int64_t>(ts.tv_sec) * 1000 + ts.tv_nsec / 1000000;
}

// Thread-local last error: every caller thread sees its own failure text.
thread_local char t_last_error[512] = {0};

void SetError(const char* fmt, ...) __attribute__((format(printf, 1, 2)));
void ClearError() { t_last_error[0] = 0; }

void SetError(const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  vsnprintf(t_last_error, sizeof(t_last_error), fmt, args);
  va_end(args);
}

// The JNI adapter stores the calling thread's JNIEnv here (see gta4_bridge_jni.cpp).
thread_local void* t_env = nullptr;

}  // namespace

// Exposed for the JNI adapter only (declared here to keep it out of the public header).
void gta4b_set_jni_env(void* env);

void gta4b_set_jni_env(void* env) { t_env = env; }

// ---------------------------------------------------------------------------
// JNI-only call shapes. On Android they cross real JNIEnv boundaries; on host the
// stub library uses plain pointers with the same calling convention.
// ---------------------------------------------------------------------------
namespace {

#if defined(GTA4B_ANDROID_JNI)

bool ReadFrameInterval(void* env, float out[2]) {
  auto* jni = static_cast<JNIEnv*>(env);
  if (!jni) {
    SetError("gta4b: se requiere JNIEnv (hilo JNI) para leer el contador de frames");
    return false;
  }
  auto* array = static_cast<jfloatArray>(g_symbols.frame_counter(jni, nullptr));
  if (!array) {
    SetError("gta4b: nativeFrameCounter devolvio null");
    return false;
  }
  jsize length = jni->GetArrayLength(array);
  if (length < 2) {
    SetError("gta4b: nativeFrameCounter devolvio un array de %d (<2)", length);
    return false;
  }
  float values[2] = {0.0f, 0.0f};
  jni->GetFloatArrayRegion(array, 0, 2, values);
  out[0] = values[0];
  out[1] = values[1];
  return true;
}

bool ReadStatusText(void* env, char* buf, size_t n) {
  auto* jni = static_cast<JNIEnv*>(env);
  if (!jni) {
    SetError("gta4b: se requiere JNIEnv (hilo JNI) para leer el estado");
    return false;
  }
  auto* text = static_cast<jstring>(g_symbols.status(jni, nullptr));
  if (!text) {
    SetError("gta4b: nativeStatus devolvio null");
    return false;
  }
  const char* utf = jni->GetStringUTFChars(text, nullptr);
  if (!utf) {
    SetError("gta4b: GetStringUTFChars fallo");
    return false;
  }
  snprintf(buf, n, "%s", utf);
  jni->ReleaseStringUTFChars(text, utf);
  return true;
}

bool BuildStartStrings(void* env, const char* game_dir, const char* save_dir,
                       const std::string& joined, const void** game_out,
                       const void** save_out, const void** options_out) {
  auto* jni = static_cast<JNIEnv*>(env);
  if (!jni) {
    SetError("gta4b: se requiere JNIEnv (hilo JNI) para iniciar el motor");
    return false;
  }
  jstring game = jni->NewStringUTF(game_dir);
  jstring save = jni->NewStringUTF(save_dir);
  jstring options = jni->NewStringUTF(joined.c_str());
  if (!game || !save || !options) {
    if (game) jni->DeleteLocalRef(game);
    if (save) jni->DeleteLocalRef(save);
    if (options) jni->DeleteLocalRef(options);
    SetError("gta4b: NewStringUTF fallo al componer los argumentos de inicio");
    return false;
  }
  *game_out = game;
  *save_out = save;
  *options_out = options;
  return true;
}

void ReleaseStartStrings(void* env, const void* game, const void* save, const void* options) {
  auto* jni = static_cast<JNIEnv*>(env);
  if (!jni) return;
  if (game) jni->DeleteLocalRef(static_cast<jstring>(const_cast<void*>(game)));
  if (save) jni->DeleteLocalRef(static_cast<jstring>(const_cast<void*>(save)));
  if (options) jni->DeleteLocalRef(static_cast<jstring>(const_cast<void*>(options)));
}

#else  // GTA4B_HOST

bool ReadFrameInterval(void* /*env*/, float out[2]) {
  // Host stub contract: the stub's nativeFrameCounter returns a pointer to its own
  // float[2] (the same two values the engine puts in a jfloatArray on device).
  auto* values = static_cast<float*>(g_symbols.frame_counter(nullptr, nullptr));
  if (!values) {
    SetError("gta4b: nativeFrameCounter devolvio null");
    return false;
  }
  out[0] = values[0];
  out[1] = values[1];
  return true;
}

bool ReadStatusText(void* /*env*/, char* buf, size_t n) {
  auto* text = static_cast<const char*>(g_symbols.status(nullptr, nullptr));
  if (!text) {
    SetError("gta4b: nativeStatus devolvio null");
    return false;
  }
  snprintf(buf, n, "%s", text);
  return true;
}

bool BuildStartStrings(void* /*env*/, const char* game_dir, const char* save_dir,
                       const std::string& joined, const void** game_out,
                       const void** save_out, const void** options_out) {
  *game_out = game_dir;
  *save_out = save_dir;
  *options_out = joined.c_str();
  return true;
}

void ReleaseStartStrings(void* /*env*/, const void* /*game*/, const void* /*save*/,
                         const void* /*options*/) {}

#endif

}  // namespace

// ---------------------------------------------------------------------------
// Public ABI
// ---------------------------------------------------------------------------

uint32_t gta4b_abi_version(void) { return GTA4B_ABI_VERSION; }

void gta4b_set_game_lib_name(const char* name) {
  if (!name || !name[0]) {
    SetError("gta4b: nombre de libreria vacio");
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  g_game_lib_name = name;
  // A library change invalidates the previous resolution.
  g_symbols = EngineSymbols{};
  g_started = false;
}

int gta4b_handshake(Gta4bHandshakeInfo* out) {
  if (!out) {
    SetError("gta4b: handshake requiere un buffer de salida");
    return GTA4B_ERR_INVALID;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  *out = Gta4bHandshakeInfo{};
  out->abi_version = GTA4B_ABI_VERSION;
  snprintf(out->game_lib_name, sizeof(out->game_lib_name), "%s", g_game_lib_name.c_str());

  if (!g_symbols.lib_handle) {
    void* handle = dlopen(g_game_lib_name.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle) {
      SetError("gta4b: dlopen(%s) fallo: %s", g_game_lib_name.c_str(), dlerror());
      return GTA4B_ERR_NOT_LOADED;
    }
    g_symbols.lib_handle = handle;
    struct Entry { const char* name; void** target; };
    Entry entries[] = {
        {"Java_com_gta4port_MainActivity_nativeStart",
         reinterpret_cast<void**>(&g_symbols.start)},
        {"Java_com_gta4port_MainActivity_nativeStatus",
         reinterpret_cast<void**>(&g_symbols.status)},
        {"Java_com_gta4port_MainActivity_nativeFrameCounter",
         reinterpret_cast<void**>(&g_symbols.frame_counter)},
        {"Java_com_gta4port_MainActivity_nativeSetSurface",
         reinterpret_cast<void**>(&g_symbols.set_surface)},
        {"Java_com_gta4port_MainActivity_nativeSetPad",
         reinterpret_cast<void**>(&g_symbols.set_pad)},
        {"Java_com_gta4port_MainActivity_nativeSetFocus",
         reinterpret_cast<void**>(&g_symbols.set_focus)},
        {"Java_com_gta4port_MainActivity_nativeSetBackground",
         reinterpret_cast<void**>(&g_symbols.set_background)},
    };
    for (Entry& entry : entries) {
      *entry.target = dlsym(handle, entry.name);
    }
    GTA4B_LOGD("gta4b: simbolos resueltos en %s", g_game_lib_name.c_str());
  }

  uint32_t mask = 0;
  if (g_symbols.start) mask |= GTA4B_SYM_NATIVE_START;
  if (g_symbols.status) mask |= GTA4B_SYM_NATIVE_STATUS;
  if (g_symbols.frame_counter) mask |= GTA4B_SYM_NATIVE_FRAME_COUNTER;
  if (g_symbols.set_surface) mask |= GTA4B_SYM_NATIVE_SET_SURFACE;
  if (g_symbols.set_pad) mask |= GTA4B_SYM_NATIVE_SET_PAD;
  if (g_symbols.set_focus) mask |= GTA4B_SYM_NATIVE_SET_FOCUS;
  if (g_symbols.set_background) mask |= GTA4B_SYM_NATIVE_SET_BACKGROUND;
  out->symbols_found_mask = mask;
  out->game_lib_loaded = 1;
  if (mask != GTA4B_SYM_REQUIRED_MASK) {
    SetError("gta4b: mascara de simbolos incompleta 0x%X (requerida 0x%X)", mask,
             GTA4B_SYM_REQUIRED_MASK);
    return GTA4B_ERR_ABI;
  }
  ClearError();
  return GTA4B_OK;
}

int gta4b_start(const char* game_dir, const char* save_dir,
                const char* const* options_kv, int count) {
  if (!game_dir || !game_dir[0] || !save_dir || !save_dir[0]) {
    SetError("gta4b: start exige game_dir y save_dir no vacios");
    return GTA4B_ERR_INVALID;
  }
  if (count < 0 || count > kMaxOptions) {
    SetError("gta4b: %d opciones fuera de rango (0..%d)", count, kMaxOptions);
    return GTA4B_ERR_INVALID;
  }
  std::string joined;
  std::vector<std::string> seen_names;
  for (int i = 0; i < count; ++i) {
    const char* pair = options_kv[i];
    if (!pair) {
      SetError("gta4b: opcion %d es NULL", i);
      return GTA4B_ERR_INVALID;
    }
    const std::string text(pair);
    const size_t equals = text.find('=');
    if (equals == std::string::npos || equals == 0 || equals > kMaxOptionName) {
      SetError("gta4b: opcion %d sin NAME= valid: '%s'", i, pair);
      return GTA4B_ERR_INVALID;
    }
    const std::string name = text.substr(0, equals);
    const std::string value = text.substr(equals + 1);
    if (name.size() > kMaxOptionName) {
      SetError("gta4b: nombre de opcion demasiado largo (%zu)", name.size());
      return GTA4B_ERR_INVALID;
    }
    for (char c : name) {
      if (!(std::isupper(static_cast<unsigned char>(c)) ||
            std::isdigit(static_cast<unsigned char>(c)) || c == '_')) {
        SetError("gta4b: NAME con caracteres invalidos: '%s'", name.c_str());
        return GTA4B_ERR_INVALID;
      }
    }
    if (value.size() > kMaxOptionValue) {
      SetError("gta4b: valor de %s demasiado largo (%zu)", name.c_str(), value.size());
      return GTA4B_ERR_INVALID;
    }
    for (char c : value) {
      if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
        SetError("gta4b: %s contiene espacios o saltos (el motor separa por espacios)",
                 name.c_str());
        return GTA4B_ERR_INVALID;
      }
    }
    for (const std::string& previous : seen_names) {
      if (previous == name) {
        SetError("gta4b: opcion duplicada %s", name.c_str());
        return GTA4B_ERR_INVALID;
      }
    }
    seen_names.push_back(name);
    if (i > 0) joined += ' ';
    joined += text;
  }

  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.start) {
    SetError("gta4b: el motor no esta cargado (handshake antes de start)");
    return GTA4B_ERR_NOT_LOADED;
  }
  const void* game_arg = nullptr;
  const void* save_arg = nullptr;
  const void* options_arg = nullptr;
  if (!BuildStartStrings(t_env, game_dir, save_dir, joined, &game_arg, &save_arg,
                         &options_arg))
    return GTA4B_ERR_ENGINE;
  GTA4B_LOGD("gta4b: start game=%s save=%s opciones=[%s]", game_dir, save_dir,
             joined.c_str());
  g_symbols.start(t_env, nullptr, game_arg, save_arg, options_arg);
  ReleaseStartStrings(t_env, game_arg, save_arg, options_arg);
  g_save_dir = save_dir;
  g_switch_dir = ParentDirectory(g_save_dir);
  g_started = true;
  ClearError();
  return GTA4B_OK;
}

int gta4b_set_option(const char* key, const char* value) {
  if (!key || !key[0] || !value) {
    SetError("gta4b: set_option exige key y value");
    return GTA4B_ERR_INVALID;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_started || g_save_dir.empty()) {
    SetError("gta4b: set_option requiere start (directorio de saves desconocido)");
    return GTA4B_ERR_NOT_LOADED;
  }
  const std::string name(key);
  if (!IsKnownSwitch(name)) {
    SetError("gta4b: '%s' no es un switch caliente del motor (graphics.cpp:215-237)",
             key);
    return GTA4B_ERR_INVALID;
  }
  const std::string text(value);
  if (name == "frame_limit" && !IsFrameLimit(text)) {
    SetError("gta4b: frame_limit solo acepta 0/30/40/60/120 (gta4_frame_limiter.h:10-13), "
             "se rechazo '%s'", value);
    return GTA4B_ERR_INVALID;
  }
  if (!IsSwitchValueValid(text)) {
    SetError("gta4b: valor invalido para %s: '%s' (graphics.cpp:240-260)", key, value);
    return GTA4B_ERR_INVALID;
  }

  // Atomic write next to the save dir: tmp + fsync + rename.
  const std::string target = g_switch_dir + "/" + name;
  const std::string tmp = target + ".gta4b.tmp";
  FILE* file = fopen(tmp.c_str(), "wb");
  if (!file) {
    SetError("gta4b: no se pudo abrir '%s' (errno %d)", tmp.c_str(), errno);
    return GTA4B_ERR_IO;
  }
  if (fwrite(text.c_str(), 1, text.size(), file) != text.size() || fflush(file) != 0) {
    fclose(file);
    remove(tmp.c_str());
    SetError("gta4b: escritura de '%s' fallida (errno %d)", tmp.c_str(), errno);
    return GTA4B_ERR_IO;
  }
  if (fsync(fileno(file)) != 0) {
    fclose(file);
    remove(tmp.c_str());
    SetError("gta4b: fsync de '%s' fallo (errno %d)", tmp.c_str(), errno);
    return GTA4B_ERR_IO;
  }
  fclose(file);
  if (rename(tmp.c_str(), target.c_str()) != 0) {
    remove(tmp.c_str());
    SetError("gta4b: rename hacia '%s' fallo (errno %d)", target.c_str(), errno);
    return GTA4B_ERR_IO;
  }
  GTA4B_LOGD("gta4b: switch %s = %s", key, value);
  ClearError();
  return GTA4B_OK;
}

int gta4b_get_frame_stats(Gta4bFrameStats* out) {
  if (!out) {
    SetError("gta4b: get_frame_stats requiere un buffer de salida");
    return GTA4B_ERR_INVALID;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  *out = Gta4bFrameStats{};
  out->abi_version = GTA4B_ABI_VERSION;
  if (!g_symbols.lib_handle || !g_symbols.frame_counter) {
    SetError("gta4b: el motor no esta cargado");
    return GTA4B_ERR_NOT_LOADED;
  }
  float interval[2] = {0.0f, 0.0f};
  if (!ReadFrameInterval(t_env, interval)) return GTA4B_ERR_NOT_LOADED;

  g_stats.fps = interval[0];
  g_stats.longest_ms = interval[1];
  g_stats.longest_samples.push_back(interval[1]);
  if (g_stats.longest_samples.size() > kStatsWindow)
    g_stats.longest_samples.erase(g_stats.longest_samples.begin());

  std::vector<float> sorted = g_stats.longest_samples;
  if (!sorted.empty()) {
    std::sort(sorted.begin(), sorted.end());
    auto percentile = [&](float fraction) {
      const size_t index = static_cast<size_t>(fraction * static_cast<float>(sorted.size() - 1));
      return sorted[index];
    };
    double sum = 0.0;
    for (float value : sorted) sum += value;
    out->avg_ms = static_cast<float>(sum / static_cast<double>(sorted.size()));
    out->p50_ms = percentile(0.50f);
    out->p95_ms = percentile(0.95f);
    out->p99_ms = percentile(0.99f);
    out->worst_ms = sorted.back();
  }
  out->fps = g_stats.fps;
  out->longest_ms = g_stats.longest_ms;
  out->sample_count = static_cast<uint32_t>(g_stats.longest_samples.size());
  out->timestamp_ms = NowMillis();
  ClearError();
  return GTA4B_OK;
}

void gta4b_set_pad(uint16_t buttons, uint8_t left_trigger, uint8_t right_trigger,
                   int16_t thumb_lx, int16_t thumb_ly, int16_t thumb_rx,
                   int16_t thumb_ry) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.set_pad) {
    SetError("gta4b: set_pad sin motor cargado");
    return;
  }
  g_symbols.set_pad(t_env, nullptr, static_cast<int>(buttons),
                    static_cast<int>(left_trigger), static_cast<int>(right_trigger),
                    static_cast<int>(thumb_lx), static_cast<int>(thumb_ly),
                    static_cast<int>(thumb_rx), static_cast<int>(thumb_ry));
}

void gta4b_set_surface(void* surface) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.set_surface) {
    SetError("gta4b: set_surface sin motor cargado");
    return;
  }
  g_symbols.set_surface(t_env, nullptr, surface);
}

void gta4b_set_focus(uint8_t focus) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.set_focus) {
    SetError("gta4b: set_focus sin motor cargado");
    return;
  }
  g_symbols.set_focus(t_env, nullptr, focus);
}

void gta4b_set_background(uint8_t background) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.set_background) {
    SetError("gta4b: set_background sin motor cargado");
    return;
  }
  g_symbols.set_background(t_env, nullptr, background);
}

int gta4b_shutdown(uint32_t reason) {
  {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (reason < 1 || reason > 15) {
      SetError("gta4b: reason %u fuera de rango (1..15)", reason);
      return GTA4B_ERR_INVALID;
    }
    if (!g_started) {
      SetError("gta4b: shutdown sin juego iniciado");
      return GTA4B_ERR_NOT_LOADED;
    }
    // Real, proven part of the B4 sequence (INTEGRATION_FEASIBILITY.md B4):
    // background freeze + surface detach. The switch/save files were already
    // written atomically (tmp+fsync+rename); the game flushes its own saves.
    if (g_symbols.set_background) g_symbols.set_background(t_env, nullptr, 1);
    if (g_symbols.set_surface) g_symbols.set_surface(t_env, nullptr, nullptr);
    g_started = false;
    g_save_dir.clear();
    g_switch_dir.clear();
  }

  // C-4 (B4) — bounded quiescence verification, WITHOUT holding the mutex:
  // after the freeze the render thread must report zero frames. The first probe
  // only resets the engine's since-last-call window (it covers pre-freeze
  // frames) and is discarded; the remaining probes must all be zero.
  // The guest threads persist either way because XamLoaderTerminateTitle is a
  // stub in the engine (imports.cpp:466): the process-owned teardown would need
  // an engine patch, which is out of scope. Both outcomes are therefore
  // reported honestly as GTA4B_ERR_ENGINE, never faked OK:
  // - "congelado y verificado": probes silent after the freeze (expected);
  // - "anomalia": the guest kept producing frames despite the freeze.
  float interval[2] = {0.0f, 0.0f};
  int taken_probes = 0;
  int alive_probes = 0;
  char status[160] = {0};
  for (int i = 0; i < GTA4B_QUIESCENCE_PROBES + 1; ++i) {
    if (i > 0) usleep(GTA4B_QUIESCENCE_INTERVAL_MS * 1000);
    if (g_symbols.frame_counter && ReadFrameInterval(t_env, interval)) {
      if (i > 0) {
        ++taken_probes;
        if (interval[0] > 0.0f) ++alive_probes;
      }
    }
    if (g_symbols.status && status[0] == '\0') ReadStatusText(t_env, status, sizeof(status));
  }
  {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (alive_probes > 0) {
      SetError("gta4b: cierre con anomalia real — el motor produjo frames en %d de %d "
               "sondeos tras la congelacion; status='%s'",
               alive_probes, taken_probes, status);
      return GTA4B_ERR_ENGINE;
    }
    SetError("gta4b: cierre congelado y verificado (%d sondeos sin frames); los hilos "
             "guest persisten porque XamLoaderTerminateTitle es stub (B4, "
             "imports.cpp:466); status='%s'",
             taken_probes, status);
    return GTA4B_ERR_ENGINE;
  }
}

int gta4b_status(char* buf, size_t n) {
  if (!buf || n == 0) {
    SetError("gta4b: status requiere buffer");
    return GTA4B_ERR_INVALID;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_symbols.lib_handle || !g_symbols.status) {
    SetError("gta4b: el motor no esta cargado");
    return GTA4B_ERR_NOT_LOADED;
  }
  if (ReadStatusText(t_env, buf, n)) {
    ClearError();
    return GTA4B_OK;
  }
  buf[0] = '\0';
  return GTA4B_ERR_NOT_LOADED;
}

int gta4b_last_error(char* buf, size_t n) {
  if (!buf || n == 0) return 0;
  snprintf(buf, n, "%s", t_last_error);
  return static_cast<int>(strlen(buf));
}
