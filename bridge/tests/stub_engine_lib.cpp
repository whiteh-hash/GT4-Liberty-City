// gta4b host test: stub engine library implementing the exact seven JNIEXPORT
// symbol names that libgta4iv.so exports (declared in
// android/src/com/gta4port/MainActivity.java:54-63, implemented in
// runtime/os/android_app.cpp:154-232).
//
// Purpose: exercise the REAL bridge code (dlopen/dlsym resolution, validation,
// option joining, switch files, stats window) against a controllable stand-in.
// This is a contract test with a test library, NOT a test against the real
// engine: runtime behaviour on device stays PENDIENTE DE VALIDACION.
//
// Host calling convention: char* strings and a float* for the frame counter,
// as consumed by the bridge's GTA4B_HOST branches.

#include <cstdarg>
#include <cstdio>
#include <cstring>

namespace {

struct StubState {
  int start_calls = 0;
  char start_game_dir[256] = {0};
  char start_save_dir[256] = {0};
  char start_options[512] = {0};
  int status_calls = 0;
  char status_text[256] = "kernel montado; hilos guest 0";
  int frame_calls = 0;
  float counter[2] = {0.0f, 0.0f};
  int surface_calls = 0;
  void* last_surface = nullptr;
  int pad_calls = 0;
  int pad[7] = {0, 0, 0, 0, 0, 0, 0};
  int focus_calls = 0;
  int last_focus = -1;
  int background_calls = 0;
  int last_background = -1;
};

StubState g_state;

}  // namespace

extern "C" {

// --- the seven engine symbols ----------------------------------------------

void Java_com_gta4port_MainActivity_nativeStart(void* /*env*/, void* /*clazz*/,
                                                const void* game_dir,
                                                const void* save_dir,
                                                const void* options) {
  ++g_state.start_calls;
  snprintf(g_state.start_game_dir, sizeof(g_state.start_game_dir), "%s",
           static_cast<const char*>(game_dir));
  snprintf(g_state.start_save_dir, sizeof(g_state.start_save_dir), "%s",
           static_cast<const char*>(save_dir));
  snprintf(g_state.start_options, sizeof(g_state.start_options), "%s",
           static_cast<const char*>(options));
}

void* Java_com_gta4port_MainActivity_nativeStatus(void* /*env*/, void* /*clazz*/) {
  ++g_state.status_calls;
  return g_state.status_text;
}

void* Java_com_gta4port_MainActivity_nativeFrameCounter(void* /*env*/, void* /*clazz*/) {
  ++g_state.frame_calls;
  return g_state.counter;
}

void Java_com_gta4port_MainActivity_nativeSetSurface(void* /*env*/, void* /*clazz*/,
                                                     void* surface) {
  ++g_state.surface_calls;
  g_state.last_surface = surface;
}

void Java_com_gta4port_MainActivity_nativeSetPad(void* /*env*/, void* /*clazz*/,
                                                 int buttons, int lt, int rt, int lx,
                                                 int ly, int rx, int ry) {
  ++g_state.pad_calls;
  g_state.pad[0] = buttons;
  g_state.pad[1] = lt;
  g_state.pad[2] = rt;
  g_state.pad[3] = lx;
  g_state.pad[4] = ly;
  g_state.pad[5] = rx;
  g_state.pad[6] = ry;
}

void Java_com_gta4port_MainActivity_nativeSetFocus(void* /*env*/, void* /*clazz*/,
                                                   unsigned char focus) {
  ++g_state.focus_calls;
  g_state.last_focus = focus;
}

void Java_com_gta4port_MainActivity_nativeSetBackground(void* /*env*/, void* /*clazz*/,
                                                        unsigned char background) {
  ++g_state.background_calls;
  g_state.last_background = background;
}

// --- hooks the test binary resolves with dlsym ------------------------------

void stub_reset() { g_state = StubState{}; }

void stub_set_counter(float fps, float longest_ms) {
  g_state.counter[0] = fps;
  g_state.counter[1] = longest_ms;
}

void stub_set_status(const char* text) {
  snprintf(g_state.status_text, sizeof(g_state.status_text), "%s", text);
}

int stub_start_calls() { return g_state.start_calls; }
const char* stub_start_game_dir() { return g_state.start_game_dir; }
const char* stub_start_save_dir() { return g_state.start_save_dir; }
const char* stub_start_options() { return g_state.start_options; }
int stub_status_calls() { return g_state.status_calls; }
int stub_frame_calls() { return g_state.frame_calls; }
int stub_surface_calls() { return g_state.surface_calls; }
void* stub_last_surface() { return g_state.last_surface; }
int stub_pad_calls() { return g_state.pad_calls; }
const int* stub_pad() { return g_state.pad; }
int stub_focus_calls() { return g_state.focus_calls; }
int stub_last_focus() { return g_state.last_focus; }
int stub_background_calls() { return g_state.background_calls; }
int stub_last_background() { return g_state.last_background; }

}  // extern "C"
