package com.example.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ABI v1 del bridge Kotlin ↔ C++ ↔ LibertyDroid. Espejo exacto de
 * `bridge/gta4_bridge.h`; los tamaños están congelados con static_assert en C++
 * y constantes aquí. Cualquier cambio exige subir la versión en ambos lados.
 *
 * Fuentes del motor (verificadas en código, 2026-12-28):
 * - nativeStart con opciones "NAME=value" separadas por espacios
 *   (runtime/os/android_app.cpp:128-141).
 * - Switches calientes re-leídos cada 1 s junto al save dir
 *   (rexglue_glue/graphics.cpp:209-267).
 * - Límites de frame nativos 0/30/40/60/120
 *   (rexglue_glue/eflc/gta4_frame_limiter.h:10-13).
 */
const val BRIDGE_ABI_VERSION = 1
const val ENGINE_LIBRARY_DEFAULT = "libgta4iv.so"
const val ENGINE_LIBRARY_EFLC = "libgta4.so"

/**
 * Piso real de API para CARGAR la librería del motor: runtime/apu/output.cpp:9
 * incluye <aaudio/AAudio.h> y la .so enlaza libaaudio directamente
 * (INTEGRATION_FEASIBILITY.md R10); libaaudio existe desde la API 26. El manifest
 * del APK del motor declara minSdk 29 (android/AndroidManifest.xml:9), pero los
 * usos Java >24 están guardados con SDK_INT (MainActivity.java:129,134), así que
 * el piso demostrable de carga es 26. El launcher conserva minSdk 24 y aplica
 * esta compuerta en tiempo de carga.
 */
const val ENGINE_MIN_API = 26

/** Códigos de error tipados del bridge (enum Gta4bError en gta4_bridge.h). */
enum class Gta4EngineError(val code: Int) {
    OK(0),
    ABI(1),
    NOT_LOADED(2),
    INVALID(3),
    IO(4),
    ENGINE(5);

    companion object {
        fun fromCode(code: Int): Gta4EngineError =
            entries.firstOrNull { it.code == code } ?: ENGINE
    }
}

/** Los 7 símbolos JNIEXPORT del motor que el bridge resuelve con dlsym. */
object Gta4bSymbols {
    const val REQUIRED_MASK = 0x7F
    val NAMES = listOf(
        "nativeStart",
        "nativeStatus",
        "nativeFrameCounter",
        "nativeSetSurface",
        "nativeSetPad",
        "nativeSetFocus",
        "nativeSetBackground",
    )

    fun missing(mask: Int): List<String> =
        NAMES.filterIndexed { index, _ -> (mask shr index) and 1 == 0 }
}

data class HandshakeInfo(
    val abiVersion: Int,
    val symbolsFoundMask: Int,
    val gameLibLoaded: Boolean,
    val gameLibName: String,
)

/**
 * Layout de Gta4bHandshakeInfo (64 bytes, congelado):
 * 0..3 abi_version (u32), 4..7 symbols_found_mask (u32), 8 game_lib_loaded (u8),
 * 12..51 game_lib_name (char[40] NUL), 52..63 reservado.
 */
object HandshakeBuffer {
    const val SIZE = 64
    private const val OFF_ABI_VERSION = 0
    private const val OFF_SYMBOLS_MASK = 4
    private const val OFF_GAME_LIB_LOADED = 8
    private const val OFF_GAME_LIB_NAME = 12
    private const val LEN_GAME_LIB_NAME = 40

    fun allocate(): ByteBuffer = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.LITTLE_ENDIAN)

    fun read(buffer: ByteBuffer): HandshakeInfo {
        val order = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        try {
            val abiVersion = buffer.getInt(OFF_ABI_VERSION)
            val symbolsMask = buffer.getInt(OFF_SYMBOLS_MASK)
            val loaded = buffer.get(OFF_GAME_LIB_LOADED).toInt() != 0
            val nameBytes = ByteArray(LEN_GAME_LIB_NAME)
            buffer.position(OFF_GAME_LIB_NAME)
            buffer.get(nameBytes)
            val name = nameBytes.takeWhile { it != 0.toByte() }
                .toByteArray()
                .toString(Charsets.UTF_8)
            return HandshakeInfo(abiVersion, symbolsMask, loaded, name)
        } finally {
            buffer.order(order)
            buffer.position(0)
        }
    }
}

data class FrameStats(
    val sampleCount: Int,
    val timestampMs: Long,
    val fps: Float,
    val longestMs: Float,
    val avgMs: Float,
    val p50Ms: Float,
    val p95Ms: Float,
    val p99Ms: Float,
    val worstMs: Float,
)

/**
 * Layout de Gta4bFrameStats (48 bytes, congelado, sin padding):
 * 0..3 abi_version (u32), 4..7 sample_count (u32), 8..15 timestamp_ms (i64),
 * 16..19 fps, 20..23 longest_ms, 24..27 avg_ms, 28..31 p50_ms, 32..35 p95_ms,
 * 36..39 p99_ms, 40..43 worst_ms, 44..47 reservado.
 */
object FrameStatsBuffer {
    const val SIZE = 48
    private const val OFF_ABI_VERSION = 0
    private const val OFF_SAMPLE_COUNT = 4
    private const val OFF_TIMESTAMP_MS = 8
    private const val OFF_FPS = 16
    private const val OFF_LONGEST_MS = 20
    private const val OFF_AVG_MS = 24
    private const val OFF_P50_MS = 28
    private const val OFF_P95_MS = 32
    private const val OFF_P99_MS = 36
    private const val OFF_WORST_MS = 40

    fun allocate(): ByteBuffer = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.LITTLE_ENDIAN)

    fun read(buffer: ByteBuffer): FrameStats {
        val order = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        try {
            return FrameStats(
                sampleCount = buffer.getInt(OFF_SAMPLE_COUNT),
                timestampMs = buffer.getLong(OFF_TIMESTAMP_MS),
                fps = buffer.getFloat(OFF_FPS),
                longestMs = buffer.getFloat(OFF_LONGEST_MS),
                avgMs = buffer.getFloat(OFF_AVG_MS),
                p50Ms = buffer.getFloat(OFF_P50_MS),
                p95Ms = buffer.getFloat(OFF_P95_MS),
                p99Ms = buffer.getFloat(OFF_P99_MS),
                worstMs = buffer.getFloat(OFF_WORST_MS),
            )
        } finally {
            buffer.order(order)
            buffer.position(0)
        }
    }

    /** Escribe una estructura completa para pruebas de redondeo sin JNI. */
    fun writeForTest(
        buffer: ByteBuffer,
        abiVersion: Int = BRIDGE_ABI_VERSION,
        sampleCount: Int,
        timestampMs: Long,
        fps: Float,
        longestMs: Float,
        avgMs: Float,
        p50Ms: Float,
        p95Ms: Float,
        p99Ms: Float,
        worstMs: Float,
    ) {
        val order = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        try {
            buffer.putInt(OFF_ABI_VERSION, abiVersion)
            buffer.putInt(OFF_SAMPLE_COUNT, sampleCount)
            buffer.putLong(OFF_TIMESTAMP_MS, timestampMs)
            buffer.putFloat(OFF_FPS, fps)
            buffer.putFloat(OFF_LONGEST_MS, longestMs)
            buffer.putFloat(OFF_AVG_MS, avgMs)
            buffer.putFloat(OFF_P50_MS, p50Ms)
            buffer.putFloat(OFF_P95_MS, p95Ms)
            buffer.putFloat(OFF_P99_MS, p99Ms)
            buffer.putFloat(OFF_WORST_MS, worstMs)
        } finally {
            buffer.order(order)
            buffer.position(0)
        }
    }
}

/** Validación pura del handshake, compartida por la fachada y sus pruebas. */
object AbiCheck {
    data class Verdict(val ok: Boolean, val failureReason: String?)

    fun validate(info: HandshakeInfo, requiredAbi: Int = BRIDGE_ABI_VERSION): Verdict {
        if (info.abiVersion != requiredAbi) {
            return Verdict(
                false,
                "Desajuste de ABI del bridge: el Kotlin exige v$requiredAbi y el nativo " +
                    "reporta v${info.abiVersion}. Actualizar ambos lados a la misma versión.",
            )
        }
        val missing = Gta4bSymbols.missing(info.symbolsFoundMask)
        if (missing.isNotEmpty()) {
            return Verdict(
                false,
                "Faltan símbolos del motor en ${info.gameLibName}: " +
                    missing.joinToString(", ") + ". La .so no corresponde a la ABI v1.",
            )
        }
        return Verdict(true, null)
    }
}
