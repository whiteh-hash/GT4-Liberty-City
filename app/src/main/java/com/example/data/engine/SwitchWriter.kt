package com.example.data.engine

import com.example.data.storage.AtomicFileStore
import java.io.File

/**
 * Escritura de los switches calientes del motor: archivos SIN extensión junto al
 * save dir (en el PADRE de save_gta4), re-leídos cada 1 s por el motor
 * (rexglue_glue/graphics.cpp:209-267).
 *
 * Reglas de validación tomadas del parser del motor (graphics.cpp:240-260):
 * - contenido de hasta 15 caracteres (el motor lee con fgets de 16 incl. NUL);
 * - primer carácter en [0-9a-z] para valores numéricos/texto, o un único 0/1/A/B
 *   para switches booleanos;
 * - frame_limit además se restringe a 0/30/40/60/120: el limiter del motor
 *   convierte cualquier otro valor en 0 = SIN LÍMITE
 *   (rexglue_glue/eflc/gta4_frame_limiter.h:62-65) y escribirlo sería un cambio
 *   silencioso e inaceptable.
 *
 * vk_driver (runtime/os/vk_driver.cpp:12-13,52) vive en el mismo directorio pero
 * SOLO se lee al inicializar la GPU: es escritura de arranque, no caliente.
 */
class SwitchWriter(private val switchesDir: File) {

    /** Escritura atómica (tmp+fsync+rename con .bak) de un switch validado. */
    fun write(key: String, value: String): Result<Unit> {
        val error = validate(key, value)
        if (error != null) return Result.failure(IllegalArgumentException(error))
        val target = File(switchesDir, key)
        return AtomicFileStore.writeAtomic(target, value)
    }

    /** Escribe todas las parejas; devuelve el primer fallo si lo hay. */
    fun writeAll(writes: List<Pair<String, String>>): Result<Unit> {
        for ((key, value) in writes) {
            val result = write(key, value)
            if (result.isFailure) return result
        }
        return Result.success(Unit)
    }

    /** Lee el valor actual de un switch (null si el archivo no existe). */
    fun read(key: String): String? {
        if (key !in ALL_SWITCHES) return null
        val target = File(switchesDir, key)
        if (!target.exists()) return null
        return runCatching { target.readText(Charsets.UTF_8).trim() }.getOrNull()
    }

    companion object {
        /** Los 23 switches calientes exactos de PresentationSwitchThread. */
        val HOT_SWITCHES: Set<String> = setOf(
            "frame_limit", "pacing_mode", "density", "draw_distance", "fog",
            "draw_distance_auto", "draw_distance_min", "shadow_min", "shadow_size",
            "shadow_range", "shadows", "shadow_cascades", "shadow_warp", "shadow_hold",
            "fps_guard", "thermal_ceiling", "audio_mix", "reuse_lighting", "store_none",
            "batch_barriers", "batch_detile", "early_tests", "quality",
        )

        /** Escrituras de arranque que NO son calientes (leídas una vez por el motor). */
        val STARTUP_SWITCHES: Set<String> = setOf("vk_driver")

        val ALL_SWITCHES: Set<String> = HOT_SWITCHES + STARTUP_SWITCHES

        /** Límites nativos del limitador (gta4_frame_limiter.h:10-13). */
        val FRAME_LIMITS: Set<String> = setOf("0", "30", "40", "60", "120")

        /** fgets(text, 16) del motor deja 15 caracteres útiles. */
        const val MAX_VALUE_CHARS = 15

        private val VALUE_REGEX = Regex("^[0-9a-z.]+$")
        private val BOOLEAN_REGEX = Regex("^[01AB]$")

        /** Devuelve null si la pareja es válida; texto del problema en caso contrario. */
        fun validate(key: String, value: String): String? {
            if (key !in ALL_SWITCHES) {
                return "'$key' no es un switch del motor (graphics.cpp:215-237 + vk_driver)"
            }
            if (value.isEmpty() || value.length > MAX_VALUE_CHARS) {
                return "valor de $key fuera de 1..$MAX_VALUE_CHARS caracteres"
            }
            val booleanForm = BOOLEAN_REGEX.matches(value)
            if (!booleanForm && !VALUE_REGEX.matches(value)) {
                return "valor de $key con caracteres fuera de [0-9a-z] o forma booleana 0/1/A/B"
            }
            if (key == "frame_limit" && value !in FRAME_LIMITS) {
                return "frame_limit solo acepta 0/30/40/60/120; '$value' sería SIN LÍMITE " +
                    "dentro del motor (gta4_frame_limiter.h:62-65)"
            }
            return null
        }
    }
}
