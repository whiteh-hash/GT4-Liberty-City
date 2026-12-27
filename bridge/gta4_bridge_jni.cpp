// gta4b: JNI adapter (Android only). Binds the ABI v1 bridge to
// com.example.engine.JniEngineNative with RegisterNatives at JNI_OnLoad, so a
// signature drift fails the library load instead of failing later in gameplay.
//
// Threading contract: every entry point receives the calling thread's JNIEnv from
// the JVM and hands it to the bridge core via gta4b_set_jni_env; the core uses it
// only for the JNI-only call shapes (NewStringUTF for start, GetStringUTFChars for
// status, GetFloatArrayRegion for the frame counter) and only on that same thread.

#include <jni.h>

#include <cstring>

extern "C" {
#include "gta4_bridge.h"
}

void gta4b_set_jni_env(void* env);

namespace {

jclass g_engine_class = nullptr;

jint ThrowIllegalState(JNIEnv* env, const char* message) {
  return env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}

jint FillHandshake(JNIEnv* env, jobject /*thiz*/, jobject buffer) {
  gta4b_set_jni_env(env);
  if (!buffer) return ThrowIllegalState(env, "gta4b: handshake buffer null");
  auto* address = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
  const jlong capacity = env->GetDirectBufferCapacity(buffer);
  if (!address || capacity < static_cast<jlong>(sizeof(Gta4bHandshakeInfo))) {
    return ThrowIllegalState(env, "gta4b: handshake buffer must be a direct ByteBuffer of 64 bytes");
  }
  Gta4bHandshakeInfo info{};
  const int result = gta4b_handshake(&info);
  std::memcpy(address, &info, sizeof(info));
  return result;
}

jint Start(JNIEnv* env, jobject /*thiz*/, jstring game_dir, jstring save_dir,
           jobjectArray options) {
  gta4b_set_jni_env(env);
  if (!game_dir || !save_dir || !options) {
    return ThrowIllegalState(env, "gta4b: start exige gameDir, saveDir y options");
  }
  const char* game = env->GetStringUTFChars(game_dir, nullptr);
  const char* save = env->GetStringUTFChars(save_dir, nullptr);
  if (!game || !save) return ThrowIllegalState(env, "gta4b: GetStringUTFChars fallo");
  const jsize count = env->GetArrayLength(options);
  const char** values = new const char*[count > 0 ? count : 1];
  for (jsize i = 0; i < count; ++i) {
    auto* item = static_cast<jstring>(env->GetObjectArrayElement(options, i));
    values[i] = item ? env->GetStringUTFChars(item, nullptr) : nullptr;
    env->DeleteLocalRef(item);
  }
  const int result = gta4b_start(game, save, values, count);
  for (jsize i = 0; i < count; ++i) {
    auto* item = static_cast<jstring>(env->GetObjectArrayElement(options, i));
    if (item && values[i]) env->ReleaseStringUTFChars(item, values[i]);
    if (item) env->DeleteLocalRef(item);
  }
  delete[] values;
  env->ReleaseStringUTFChars(game_dir, game);
  env->ReleaseStringUTFChars(save_dir, save);
  return result;
}

jint SetOption(JNIEnv* env, jobject /*thiz*/, jstring key, jstring value) {
  gta4b_set_jni_env(env);
  if (!key || !value) return ThrowIllegalState(env, "gta4b: setOption exige key y value");
  const char* key_utf = env->GetStringUTFChars(key, nullptr);
  const char* value_utf = env->GetStringUTFChars(value, nullptr);
  if (!key_utf || !value_utf) return ThrowIllegalState(env, "gta4b: GetStringUTFChars fallo");
  const int result = gta4b_set_option(key_utf, value_utf);
  env->ReleaseStringUTFChars(key, key_utf);
  env->ReleaseStringUTFChars(value, value_utf);
  return result;
}

jint GetFrameStats(JNIEnv* env, jobject /*thiz*/, jobject buffer) {
  gta4b_set_jni_env(env);
  if (!buffer) return ThrowIllegalState(env, "gta4b: frame stats buffer null");
  auto* address = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
  const jlong capacity = env->GetDirectBufferCapacity(buffer);
  if (!address || capacity < static_cast<jlong>(sizeof(Gta4bFrameStats))) {
    return ThrowIllegalState(env, "gta4b: frame stats buffer must be a direct ByteBuffer of 48 bytes");
  }
  Gta4bFrameStats stats{};
  const int result = gta4b_get_frame_stats(&stats);
  std::memcpy(address, &stats, sizeof(stats));
  return result;
}

void SetPad(JNIEnv* env, jobject /*thiz*/, jint buttons, jint lt, jint rt, jint lx, jint ly,
            jint rx, jint ry) {
  gta4b_set_jni_env(env);
  // The bridge narrows to the engine's pad types (u16/u8/i16) and clamps; the
  // engine clamps again (android_app.cpp:193-199).
  gta4b_set_pad(static_cast<uint16_t>(buttons), static_cast<uint8_t>(lt),
                static_cast<uint8_t>(rt), static_cast<int16_t>(lx),
                static_cast<int16_t>(ly), static_cast<int16_t>(rx),
                static_cast<int16_t>(ry));
}

void SetSurface(JNIEnv* env, jobject /*thiz*/, jobject surface) {
  gta4b_set_jni_env(env);
  gta4b_set_surface(surface);
}

void SetFocus(JNIEnv* env, jobject /*thiz*/, jboolean focus) {
  gta4b_set_jni_env(env);
  gta4b_set_focus(focus ? 1 : 0);
}

void SetBackground(JNIEnv* env, jobject /*thiz*/, jboolean background) {
  gta4b_set_jni_env(env);
  gta4b_set_background(background ? 1 : 0);
}

jint Shutdown(JNIEnv* env, jobject /*thiz*/, jint reason) {
  gta4b_set_jni_env(env);
  return gta4b_shutdown(static_cast<uint32_t>(reason));
}

jstring Status(JNIEnv* env, jobject /*thiz*/) {
  gta4b_set_jni_env(env);
  char buffer[2048];
  const int result = gta4b_status(buffer, sizeof(buffer));
  if (result != GTA4B_OK && buffer[0] == '\0') return nullptr;
  return env->NewStringUTF(buffer);
}

jstring LastError(JNIEnv* env, jobject /*thiz*/) {
  gta4b_set_jni_env(env);
  char buffer[512];
  gta4b_last_error(buffer, sizeof(buffer));
  return env->NewStringUTF(buffer);
}

jint AbiVersion(JNIEnv* env, jobject /*thiz*/) {
  (void)env;  // la versión de ABI no usa JNI; parámetro requerido por la firma
  return static_cast<jint>(gta4b_abi_version());
}

const JNINativeMethod kMethods[] = {
    {"handshake", "(Ljava/nio/ByteBuffer;)I",
     reinterpret_cast<void*>(FillHandshake)},
    {"start", "(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;)I",
     reinterpret_cast<void*>(Start)},
    {"setOption", "(Ljava/lang/String;Ljava/lang/String;)I",
     reinterpret_cast<void*>(SetOption)},
    {"getFrameStats", "(Ljava/nio/ByteBuffer;)I",
     reinterpret_cast<void*>(GetFrameStats)},
    {"setPad", "(IIIIIII)V", reinterpret_cast<void*>(SetPad)},
    {"setSurface", "(Ljava/lang/Object;)V", reinterpret_cast<void*>(SetSurface)},
    {"setFocus", "(Z)V", reinterpret_cast<void*>(SetFocus)},
    {"setBackground", "(Z)V", reinterpret_cast<void*>(SetBackground)},
    {"shutdown", "(I)I", reinterpret_cast<void*>(Shutdown)},
    {"status", "()Ljava/lang/String;", reinterpret_cast<void*>(Status)},
    {"lastError", "()Ljava/lang/String;", reinterpret_cast<void*>(LastError)},
    {"abiVersion", "()I", reinterpret_cast<void*>(AbiVersion)},
};

}  // namespace

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
  JNIEnv* env = nullptr;
  if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
    return JNI_ERR;
  }
  jclass clazz = env->FindClass("com/example/engine/JniEngineNative");
  if (!clazz) return JNI_ERR;
  if (env->RegisterNatives(clazz, kMethods,
                           sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) {
    return JNI_ERR;
  }
  g_engine_class = static_cast<jclass>(env->NewGlobalRef(clazz));
  return JNI_VERSION_1_6;
}
