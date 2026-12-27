// gta4b host contract test: exercises the real bridge implementation
// (gta4_bridge.cpp, GTA4B_HOST branches) against the stub engine library
// (libgta4iv_test.so) built from stub_engine_lib.cpp.
//
// What this proves: dlopen/dlsym resolution of the engine's seven JNIEXPORT
// symbols, ABI handshake + mask, option validation and joining, hot-switch file
// writes with the engine's parser rules, frame-stats window math, pad/surface/
// focus/background forwarding, shutdown C-4 (quiescence verification), last-error text.
//
// What this does NOT prove (PENDIENTE DE VALIDACION on device with the real
// libgta4iv.so): Vulkan surface present, guest-thread boot, real frame counter
// values, engine-side switch application and gameplay input.

#include "../gta4_bridge.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <sys/stat.h>
#include <cstring>
#include <dlfcn.h>
#include <string>
#include <unistd.h>

namespace {

int g_failures = 0;
int g_checks = 0;

void Check(bool condition, const char* name) {
  ++g_checks;
  if (condition) {
    std::printf("  PASS  %s\n", name);
  } else {
    ++g_failures;
    std::printf("  FAIL  %s\n", name);
  }
}

void CheckEqInt(long long actual, long long expected, const char* name) {
  ++g_checks;
  if (actual == expected) {
    std::printf("  PASS  %s (%lld)\n", name, actual);
  } else {
    ++g_failures;
    std::printf("  FAIL  %s (esperado %lld, obtenido %lld)\n", name, expected, actual);
  }
}

void CheckNear(float actual, float expected, const char* name) {
  ++g_checks;
  if (std::fabs(actual - expected) < 0.01f) {
    std::printf("  PASS  %s (%.2f)\n", name, static_cast<double>(actual));
  } else {
    ++g_failures;
    std::printf("  FAIL  %s (esperado %.2f, obtenido %.2f)\n", name,
                static_cast<double>(expected), static_cast<double>(actual));
  }
}

const char* LastError() {
  static char buffer[512];
  gta4b_last_error(buffer, sizeof(buffer));
  return buffer;
}

// Temp workspace: <tmp>/save_gta4 -> the engine reads switches from <tmp>.
std::string g_tmp;
std::string SaveDir() { return g_tmp + "/save_gta4"; }
void EnsureSaveDir() { mkdir(SaveDir().c_str(), 0755); }
std::string SwitchPath(const char* name) { return g_tmp + "/" + name; }

// Hook accessors on the stub library, resolved with dlsym (the bridge talks to the
// dlopen'd copy, so the hooks must come from the same copy).
void* g_stub = nullptr;

void StubReset() { reinterpret_cast<void (*)()>(dlsym(g_stub, "stub_reset"))(); }
void StubSetCounter(float fps, float ms) {
  reinterpret_cast<void (*)(float, float)>(dlsym(g_stub, "stub_set_counter"))(fps, ms);
}
void StubSetStatus(const char* text) {
  reinterpret_cast<void (*)(const char*)>(dlsym(g_stub, "stub_set_status"))(text);
}
int StubStartCalls() {
  return reinterpret_cast<int (*)()>(dlsym(g_stub, "stub_start_calls"))();
}
const char* StubStartGameDir() {
  return reinterpret_cast<const char* (*)()>(dlsym(g_stub, "stub_start_game_dir"))();
}
const char* StubStartSaveDir() {
  return reinterpret_cast<const char* (*)()>(dlsym(g_stub, "stub_start_save_dir"))();
}
const char* StubStartOptions() {
  return reinterpret_cast<const char* (*)()>(dlsym(g_stub, "stub_start_options"))();
}
int StubSurfaceCalls() {
  return reinterpret_cast<int (*)()>(dlsym(g_stub, "stub_surface_calls"))();
}
void* StubLastSurface() {
  return reinterpret_cast<void* (*)()>(dlsym(g_stub, "stub_last_surface"))();
}
int StubPadCalls() {
  return reinterpret_cast<int (*)()>(dlsym(g_stub, "stub_pad_calls"))();
}
const int* StubPad() {
  return reinterpret_cast<const int* (*)()>(dlsym(g_stub, "stub_pad"))();
}
int StubBackgroundCalls() {
  return reinterpret_cast<int (*)()>(dlsym(g_stub, "stub_background_calls"))();
}
int StubLastBackground() {
  return reinterpret_cast<int (*)()>(dlsym(g_stub, "stub_last_background"))();
}

void Section(const char* title) { std::printf("\n== %s ==\n", title); }

}  // namespace

int main() {
  std::printf("gta4b contrato de host — bridge ABI v%u contra libreria de prueba\n",
              gta4b_abi_version());

  // Workspace under /tmp: the switch files must be writable.
  char pattern[] = "/tmp/gta4b_host_test_XXXXXX";
  if (!mkdtemp(pattern)) {
    std::printf("FATAL: mkdtemp fallo\n");
    return 2;
  }
  g_tmp = pattern;
  EnsureSaveDir();  // creates <tmp>/save_gta4 like the launcher does before start
  Section("Entorno de prueba");
  std::printf("  workspace: %s\n", g_tmp.c_str());

  Section("ABI version y handshake");
  CheckEqInt(gta4b_abi_version(), 1, "gta4b_abi_version == 1");

  Gta4bHandshakeInfo info{};
  CheckEqInt(gta4b_handshake(nullptr), GTA4B_ERR_INVALID, "handshake NULL -> ERR_INVALID");

  gta4b_set_game_lib_name("./libgta4iv_que_no_existe.so");
  CheckEqInt(gta4b_handshake(&info), GTA4B_ERR_NOT_LOADED,
             "handshake sin motor -> ERR_NOT_LOADED");
  CheckEqInt(info.game_lib_loaded, 0, "probe honesto: game_lib_loaded == 0");
  Check(std::strstr(info.game_lib_name, "que_no_existe") != nullptr,
        "handshake reporta el nombre pedido");

  gta4b_set_game_lib_name("./libgta4iv_test.so");
  CheckEqInt(gta4b_handshake(&info), GTA4B_OK, "handshake con libreria de prueba -> OK");
  CheckEqInt(info.game_lib_loaded, 1, "game_lib_loaded == 1");
  CheckEqInt(info.symbols_found_mask, GTA4B_SYM_REQUIRED_MASK,
             "los 7 simbolos del motor resueltos (mask 0x7F)");
  CheckEqInt(info.abi_version, 1, "handshake abi_version == 1");

  g_stub = dlopen("./libgta4iv_test.so", RTLD_NOW);
  if (!g_stub) {
    std::printf("FATAL: no se pudo abrir la libreria de prueba: %s\n", dlerror());
    return 2;
  }
  StubReset();

  Section("start: validacion y union de opciones");
  CheckEqInt(gta4b_start(nullptr, SaveDir().c_str(), nullptr, 0), GTA4B_ERR_INVALID,
             "game_dir NULL -> ERR_INVALID");
  CheckEqInt(gta4b_start("", SaveDir().c_str(), nullptr, 0), GTA4B_ERR_INVALID,
             "game_dir vacio -> ERR_INVALID");
  const char* bad_name[] = {"gta4_res=1"};  // lowercase NAME
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), bad_name, 1), GTA4B_ERR_INVALID,
             "NAME en minusculas -> ERR_INVALID");
  const char* no_equals[] = {"GTA4_RES"};
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), no_equals, 1), GTA4B_ERR_INVALID,
             "opcion sin '=' -> ERR_INVALID");
  const char* spaced_value[] = {"GTA4_RES=960 540"};
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), spaced_value, 1), GTA4B_ERR_INVALID,
             "valor con espacio -> ERR_INVALID");
  const char* duplicates[] = {"GTA4_RES=1", "GTA4_RES=2"};
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), duplicates, 2), GTA4B_ERR_INVALID,
             "NAME duplicado -> ERR_INVALID");
  const char* out_of_range[65];
  for (auto& item : out_of_range) item = "GTA4_X=1";
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), out_of_range, 65), GTA4B_ERR_INVALID,
             "65 opciones -> ERR_INVALID");
  CheckEqInt(StubStartCalls(), 0, "ninguna llamada al motor tras validaciones");

  const char* options[] = {"GTA4_RES=960x540",
                           "GTA4_XENIA_CVARS_DEFAULTS=texture_cache_memory_limit_soft=128,"
                           "texture_cache_memory_limit_hard=384",
                           "GTA4_TOUCH=0"};
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), options, 3), GTA4B_OK,
             "start con 3 opciones validas -> OK");
  CheckEqInt(StubStartCalls(), 1, "el motor recibio exactamente 1 nativeStart");
  Check(std::strcmp(StubStartGameDir(), "/game") == 0, "game_dir reenviado intacto");
  Check(std::strcmp(StubStartSaveDir(), SaveDir().c_str()) == 0,
        "save_dir reenviado intacto");
  Check(std::strcmp(StubStartOptions(),
                    "GTA4_RES=960x540 "
                    "GTA4_XENIA_CVARS_DEFAULTS=texture_cache_memory_limit_soft=128,"
                    "texture_cache_memory_limit_hard=384 GTA4_TOUCH=0") == 0,
        "opciones unidas con espacios (('=' interno del valor permitido))");
  Check(std::strstr(LastError(), "") != nullptr, "last_error vacio tras exito");

  Section("set_option: switches calientes con reglas del motor");
  CheckEqInt(gta4b_set_option("frame_limit", "60"), GTA4B_OK,
             "frame_limit=60 -> OK");
  CheckEqInt(gta4b_set_option("frame_limit", "45"), GTA4B_ERR_INVALID,
             "frame_limit=45 rechazado (no nativo: gta4_frame_limiter.h:10-13)");
  CheckEqInt(gta4b_set_option("frame_limit", "20"), GTA4B_ERR_INVALID,
             "frame_limit=20 rechazado (el limitador lo volveria 0 = sin limite)");
  CheckEqInt(gta4b_set_option("pacing_mode", "A"), GTA4B_OK,
             "pacing_mode=A (forma booleana) -> OK");
  CheckEqInt(gta4b_set_option("quality", "alta"), GTA4B_OK, "quality=alta -> OK");
  CheckEqInt(gta4b_set_option("draw_distance", "0.9"), GTA4B_OK,
             "draw_distance=0.9 -> OK");
  CheckEqInt(gta4b_set_option("shadows", "1"), GTA4B_OK, "shadows=1 -> OK");
  CheckEqInt(gta4b_set_option("density", "0.8"), GTA4B_OK, "density=0.8 -> OK");
  CheckEqInt(gta4b_set_option("vk_driver", "turnip"), GTA4B_ERR_INVALID,
             "vk_driver rechazado en caliente (solo se lee al inicio: vk_driver.cpp:52)");
  CheckEqInt(gta4b_set_option("no_existe", "1"), GTA4B_ERR_INVALID,
             "switch desconocido -> ERR_INVALID");
  CheckEqInt(gta4b_set_option("quality", "muy larga y con espacios"), GTA4B_ERR_INVALID,
             "valor con espacio -> ERR_INVALID");
  CheckEqInt(gta4b_set_option("quality", "0123456789abcdef"), GTA4B_ERR_INVALID,
             "valor de 16 chars rechazado (fgets de 16 incl NUL)");

  FILE* file = std::fopen(SwitchPath("frame_limit").c_str(), "rb");
  Check(file != nullptr, "archivo frame_limit escrito junto al save dir");
  if (file) {
    char text[32] = {0};
    if (std::fgets(text, sizeof(text), file) == nullptr) {
      text[0] = '\0';
    }
    std::fclose(file);
    Check(std::strcmp(text, "60") == 0, "contenido de frame_limit == '60'");
  }
  file = std::fopen(SwitchPath("quality").c_str(), "rb");
  if (file) {
    char text[32] = {0};
    if (std::fgets(text, sizeof(text), file) == nullptr) {
      text[0] = '\0';
    }
    std::fclose(file);
    Check(std::strcmp(text, "alta") == 0, "contenido de quality == 'alta'");
  } else {
    Check(false, "contenido de quality == 'alta'");
  }
  Check(std::fopen(SwitchPath("frame_limit.gta4b.tmp").c_str(), "rb") == nullptr,
        "sin archivo .tmp residual (escritura atomica tmp+rename)");

  Section("get_frame_stats: ventana de 240 muestras");
  StubSetCounter(59.0f, 17.0f);
  Gta4bFrameStats stats{};
  CheckEqInt(gta4b_get_frame_stats(&stats), GTA4B_OK, "primera lectura -> OK");
  CheckEqInt(gta4b_get_frame_stats(nullptr), GTA4B_ERR_INVALID,
             "NULL -> ERR_INVALID");
  const float samples[5][2] = {{59.0f, 17.0f}, {58.0f, 18.0f}, {60.0f, 15.0f},
                               {57.0f, 22.0f}, {60.0f, 16.0f}};
  for (const auto& sample : samples) {
    StubSetCounter(sample[0], sample[1]);
    CheckEqInt(gta4b_get_frame_stats(&stats), GTA4B_OK, "lectura de contador");
  }
  CheckEqInt(stats.abi_version, 1, "stats abi_version == 1");
  CheckNear(stats.fps, 60.0f, "stats.fps == ultimo intervalo (60)");
  CheckNear(stats.longest_ms, 16.0f, "stats.longest_ms == ultimo (16 ms)");
  CheckEqInt(stats.sample_count, 6, "ventana contiene 6 muestras");
  // Samples pushed: 17 (first read) + 17,18,15,22,16 -> sorted 15,16,17,17,18,22
  CheckNear(stats.avg_ms, 17.5f, "stats.avg_ms == 17.5");
  CheckNear(stats.p50_ms, 17.0f, "stats.p50_ms == 17");
  CheckNear(stats.worst_ms, 22.0f, "stats.worst_ms == 22");
  Check(stats.timestamp_ms > 1600000000000LL, "timestamp en epoch ms");
  StubSetCounter(30.0f, 33.3f);
  for (int i = 0; i < 300; ++i) gta4b_get_frame_stats(&stats);
  CheckEqInt(stats.sample_count, 240, "ventana limitada a 240 muestras");

  Section("pad, surface, foco y fondo: reenvio fiel");
  gta4b_set_pad(0xFFFF, 255, 128, -32768, 32767, -1, 1);
  CheckEqInt(StubPadCalls(), 1, "nativeSetPad llamado");
  const int* pad = StubPad();
  CheckEqInt(pad[0], 0xFFFF, "botones u16 intactos");
  CheckEqInt(pad[1], 255, "trigger izquierdo 0..255");
  CheckEqInt(pad[2], 128, "trigger derecho 0..255");
  CheckEqInt(pad[3], -32768, "thumb LX i16 min");
  CheckEqInt(pad[4], 32767, "thumb LY i16 max (Y arriba)");
  CheckEqInt(pad[5], -1, "thumb RX i16");
  CheckEqInt(pad[6], 1, "thumb RY i16");

  int before = StubSurfaceCalls();
  gta4b_set_surface(nullptr);
  CheckEqInt(StubSurfaceCalls(), before + 1, "nativeSetSurface(NULL) reenviado");
  gta4b_set_surface(reinterpret_cast<void*>(0x1234));
  Check(StubLastSurface() == reinterpret_cast<void*>(0x1234),
        "puntero de superficie reenviado sin cambio");

  gta4b_set_focus(0);
  gta4b_set_background(1);
  CheckEqInt(StubBackgroundCalls(), 1, "nativeSetBackground reenviado");
  CheckEqInt(StubLastBackground(), 1, "fondo = 1");

  Section("status");
  StubSetStatus("kernel montado; swap 42");
  char status[256];
  CheckEqInt(gta4b_status(status, sizeof(status)), GTA4B_OK, "status -> OK");
  Check(std::strcmp(status, "kernel montado; swap 42") == 0,
        "texto de estado reenviado");
  CheckEqInt(gta4b_status(nullptr, 10), GTA4B_ERR_INVALID, "status NULL -> ERR_INVALID");

  Section("shutdown C-4 (congelacion + verificacion de quiescencia)");
  // La congelacion (nativeSetBackground(true)) detiene el render: el counter
  // del stub vuelve a cero antes de pedir el cierre.
  StubSetCounter(0.0f, 0.0f);
  CheckEqInt(gta4b_shutdown(0), GTA4B_ERR_INVALID, "reason 0 -> ERR_INVALID");
  CheckEqInt(gta4b_shutdown(16), GTA4B_ERR_INVALID, "reason 16 -> ERR_INVALID");
  const int result = gta4b_shutdown(3);
  CheckEqInt(result, GTA4B_ERR_ENGINE,
             "shutdown devuelve ERR_ENGINE (los hilos guest persisten; stub B4)");
  CheckEqInt(StubBackgroundCalls(), 2, "shutdown congelo (background=1)");
  CheckEqInt(StubLastBackground(), 1, "background == 1");
  Check(StubLastSurface() == nullptr, "shutdown desacoplo la superficie");
  Check(std::strstr(LastError(), "congelado y verificado") != nullptr,
        "last_error reporta la quiescencia verificada (counter del stub en cero)");
  Check(std::strstr(LastError(), "imports.cpp:466") != nullptr,
        "last_error cita el stub de XamLoaderTerminateTitle (B4)");
  CheckEqInt(gta4b_set_option("quality", "alta"), GTA4B_ERR_NOT_LOADED,
             "set_option tras shutdown -> ERR_NOT_LOADED");

  Section("reinicio tras shutdown + anomalia de quiescencia (C-4)");
  // El bridge resetea su estado en shutdown: start vuelve a ser posible (el
  // launcher puede rearmlar la sesion). El motor real seguiria vivo por el
  // stub B4; el contraste de evidencia es lo que se verifica aqui.
  CheckEqInt(gta4b_start("/game", SaveDir().c_str(), nullptr, 0), GTA4B_OK,
             "start tras shutdown -> OK (estado reinicializado)");
  StubSetCounter(60.0f, 16.0f);  // el guest SIGUE produciendo frames tras congelar
  const int anomaly = gta4b_shutdown(2);
  CheckEqInt(anomaly, GTA4B_ERR_ENGINE, "anomalia -> ERR_ENGINE (nunca OK fingido)");
  Check(std::strstr(LastError(), "anomalia real") != nullptr,
        "last_error distingue la anomalia de la quiescencia verificada");
  StubSetCounter(0.0f, 0.0f);

  std::printf("\n%d comprobaciones, %d fallos\n", g_checks, g_failures);
  if (g_failures == 0) {
    std::printf("CONTRATO DE HOST: OK\n");
    return 0;
  }
  std::printf("CONTRATO DE HOST: FALLIDO\n");
  return 1;
}
