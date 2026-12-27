// gta4b: typed, versioned bridge between the Liberty IV launcher (Kotlin) and the
// LibertyDroid engine native library (libgta4iv.so). ABI v1.
//
// Design rules (spec v2.0 section 9 + INTEGRATION_PLAN.md section 3):
// - The bridge never modifies the engine. It resolves the engine's JNIEXPORT symbols
//   with dlopen/dlsym and forwards validated calls.
// - Every call validates its input and returns a typed error code; text detail goes
//   to a thread-local last-error buffer (gta4b_last_error).
// - The ABI layout is frozen: static_assert sizes live at the bottom of this header.
//   Any change bumps GTA4B_ABI_VERSION and the Kotlin mirror (EngineAbi.kt).
//
// Engine facts this contract is built on (LibertyDroid, verified 2026-12-28):
// - nativeStart(gameDir, saveDir, options): space-separated NAME=value pairs, each
//   setenv'd (runtime/os/android_app.cpp:128-141); guest thread with 64 MB stack.
// - Hot switches: files named e.g. "frame_limit" in the PARENT of the save dir,
//   re-read every 1 s (rexglue_glue/graphics.cpp:209-267); 16-byte fgets, values
//   trimmed of " \r\n", boolean switches accept 0/1 or A/B.
// - Frame limiter only accepts 0/30/40/60/120 (rexglue_glue/eflc/gta4_frame_limiter.h:10-13);
//   an unsupported value is coerced to 0 = unlimited (gta4_frame_limiter.h:62-65),
//   so the bridge rejects anything outside that set instead of writing it.
// - Pad: nativeSetPad(buttons u16, triggers u8, thumbs i16, Y up)
//   (runtime/os/android_app.cpp:189-203, runtime/os/touch_pad.h).
#ifndef GTA4_BRIDGE_H
#define GTA4_BRIDGE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define GTA4B_ABI_VERSION 1u

// Typed error codes, mirrored in Kotlin (EngineAbi.kt Gta4EngineError).
enum Gta4bError {
  GTA4B_OK = 0,            // success
  GTA4B_ERR_ABI = 1,       // ABI version or required symbol mismatch
  GTA4B_ERR_NOT_LOADED = 2, // engine library or engine call not available yet
  GTA4B_ERR_INVALID = 3,   // caller input failed validation
  GTA4B_ERR_IO = 4,        // filesystem failure (switch writes)
  GTA4B_ERR_ENGINE = 5     // engine-dependent condition (partial shutdown, etc.)
};

// Handshake info layout (64 bytes, frozen).
typedef struct Gta4bHandshakeInfo {
  uint32_t abi_version;        // offset 0:  GTA4B_ABI_VERSION the bridge was built with
  uint32_t symbols_found_mask; // offset 4:  GTA4B_SYM_* bits found via dlsym
  uint8_t  game_lib_loaded;    // offset 8:  1 when the engine library was dlopen'd
  uint8_t  reserved0[3];       // offset 9:  zero
  char     game_lib_name[40];  // offset 12: NUL-terminated, "" when not loaded
  char     reserved1[12];      // offset 52: zero
} Gta4bHandshakeInfo;

// Frame statistics layout (48 bytes, frozen, no padding: int64 at offset 8).
// Percentiles run over the longest-frame samples the engine reported per poll
// interval (nativeFrameCounter returns {frames per second, longest frame in ms}
// since the previous call, runtime/os/android_app.cpp:161-171); the launcher polls
// every 500 ms.
typedef struct Gta4bFrameStats {
  uint32_t abi_version;   // offset 0
  uint32_t sample_count;  // offset 4: samples currently in the window (max 240)
  int64_t  timestamp_ms;  // offset 8: epoch ms of this sample (wall clock)
  float    fps;           // offset 16: engine FPS over the last poll interval
  float    longest_ms;    // offset 20: engine longest frame over the last interval
  float    avg_ms;        // offset 24: mean longest_ms over the window
  float    p50_ms;        // offset 28
  float    p95_ms;        // offset 32
  float    p99_ms;        // offset 36
  float    worst_ms;      // offset 40
  uint32_t reserved;      // offset 44: zero
} Gta4bFrameStats;

// dlsym mask bits. The bridge requires ALL of them; the mask reports what was found.
#define GTA4B_SYM_NATIVE_START          (1u << 0)
#define GTA4B_SYM_NATIVE_STATUS         (1u << 1)
#define GTA4B_SYM_NATIVE_FRAME_COUNTER  (1u << 2)
#define GTA4B_SYM_NATIVE_SET_SURFACE    (1u << 3)
#define GTA4B_SYM_NATIVE_SET_PAD        (1u << 4)
#define GTA4B_SYM_NATIVE_SET_FOCUS      (1u << 5)
#define GTA4B_SYM_NATIVE_SET_BACKGROUND (1u << 6)
#define GTA4B_SYM_REQUIRED_MASK 0x7Fu

// ---- ABI functions ---------------------------------------------------------

// Constant ABI version of this bridge build (no state involved).
uint32_t gta4b_abi_version(void);

// Optional, before handshake: which engine library to resolve. Defaults to
// "libgta4iv.so" (GTA IV); "libgta4.so" selects EFLC. Copies the name.
void gta4b_set_game_lib_name(const char* name);

// Resolves the engine library and reports what was found. Returns GTA4B_OK and
// fills *out (never partial) when the library could be probed; GTA4B_ERR_NOT_LOADED
// still fills *out with game_lib_loaded = 0 (honest probe result, not a failure to
// report). GTA4B_ERR_INVALID only when out is NULL.
int gta4b_handshake(Gta4bHandshakeInfo* out);

// Starts the engine guest thread: forwards to the engine's nativeStart with the
// options joined as "NAME=value NAME2=value2 ..." (android_app.cpp:128-141).
// Validation: game_dir/save_dir non-empty, 1..64 options, NAME matches
// [A-Z0-9_]+ (1..64 chars), VALUE without space/CR/LF (<=256 chars, '=' allowed
// inside the value, the engine splits at the first '='), no duplicate NAME.
// Errors: GTA4B_ERR_NOT_LOADED (engine missing), GTA4B_ERR_INVALID (validation),
// GTA4B_ERR_ENGINE (engine call unavailable despite handshake success).
int gta4b_start(const char* game_dir, const char* save_dir,
                const char* const* options_kv, int count);

// Writes one hot switch file (tmp + fsync + rename) next to the save dir given to
// gta4b_start; the engine's PresentationSwitchThread picks it up within 1 s.
// Validation mirrors the engine parser (graphics.cpp:240-260) and additionally
// restricts frame_limit to 0/30/40/60/120. Errors: GTA4B_ERR_NOT_LOADED (before
// start), GTA4B_ERR_INVALID (unknown key or value), GTA4B_ERR_IO (filesystem).
int gta4b_set_option(const char* key, const char* value);

// Polls the engine frame counter and appends the interval sample to a 240-sample
// window. Must be called periodically (launcher cadence: 500 ms) to keep the
// window rolling; the engine reports values since the previous call.
int gta4b_get_frame_stats(Gta4bFrameStats* out);

// Forwards pad state to the engine's nativeSetPad. Values are the engine's pad
// contract: buttons as XAMINPUT_GAMEPAD_* bits (u16), triggers 0..255, thumbs
// -32768..32767 (Y up). Out-of-range values are clamped and recorded in
// last_error; the engine clamps again (android_app.cpp:193-199). No return value:
// the pad channel has no failure mode beyond the library missing, which start
// already reports.
void gta4b_set_pad(uint16_t buttons, uint8_t left_trigger, uint8_t right_trigger,
                   int16_t thumb_lx, int16_t thumb_ly, int16_t thumb_rx,
                   int16_t thumb_ry);

// Forwards an Android Surface (jobject on device) to the engine's nativeSetSurface,
// or NULL to detach. The surface lifetime belongs to the launcher.
void gta4b_set_surface(void* surface);

// Focus loss (the engine presses START for 200 ms unless the pause menu is open,
// android_app.cpp:212-223) and background freeze (android_app.cpp:225+).
void gta4b_set_focus(uint8_t focus);
void gta4b_set_background(uint8_t background);

// Shutdown sequence (C-4, B4): background freeze + surface detach, then a
// bounded quiescence verification (first probe resets the engine's
// since-last-call window; the following GTA4B_QUIESCENCE_PROBES probes must
// report zero frames). The guest threads persist because XamLoaderTerminateTitle
// is a stub in the engine (imports.cpp:466) and patching the engine is out of
// scope, so both verified-freeze and frame-anomaly outcomes return
// GTA4B_ERR_ENGINE with the evidence in last_error — success is never faked.
// reason values 1..15.
int gta4b_shutdown(uint32_t reason);

// Copies the engine's nativeStatus() text (os::status::Describe()) into buf.
// Returns GTA4B_OK, GTA4B_ERR_NOT_LOADED (engine missing) or GTA4B_ERR_INVALID
// (buf NULL / n 0). The text is truncated to n-1 with a NUL.
int gta4b_status(char* buf, size_t n);

// Copies the last error text of the CALLING THREAD into buf ("" when none).
// Returns the number of bytes written excluding the NUL.
int gta4b_last_error(char* buf, size_t n);

#ifdef __cplusplus
}  // extern "C"
#endif

// ---- frozen ABI sizes ------------------------------------------------------
#ifdef __cplusplus
static_assert(sizeof(Gta4bHandshakeInfo) == 64, "Gta4bHandshakeInfo is ABI v1 frozen at 64 bytes");
static_assert(sizeof(Gta4bFrameStats) == 48, "Gta4bFrameStats is ABI v1 frozen at 48 bytes");
#endif

#endif  // GTA4_BRIDGE_H
