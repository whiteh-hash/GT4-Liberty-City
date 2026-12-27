package com.example.engine

import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.QualityLevel
import com.example.data.model.VulkanBackendOption

/**
 * Traducción tipada de EngineConfig a las claves REALES del motor LibertyDroid.
 * Cada clave existe en el código del motor (INTEGRATION_PLAN.md §4, verificado
 * 2026-12-28); las opciones del launcher sin clave real NO se inventan: aparecen
 * en [Mapping.unsupported] y la UI debe presentarlas como no disponibles.
 *
 * Canales:
 * - Switches calientes: archivos junto al save dir (padre de save_gta4), re-leídos
 *   cada 1 s por el motor (rexglue_glue/graphics.cpp:209-267). La primera lectura
 *   ocurre antes del primer frame, así que escribirlos antes de start también
 *   funciona para claves "solo al inicio".
 * - vk_driver: archivo en el mismo directorio pero leído UNA VEZ al inicializar
 *   la GPU (runtime/os/vk_driver.cpp:12-13,52); no es un switch caliente y el
 *   bridge lo rechaza en caliente a propósito.
 *
 * Decisión del usuario aplicada (C-1): los límites del selector son los nativos
 * de IsSupportedLimit (0/30/40/60/120, gta4_frame_limiter.h:10-13); 45 no es una
 * opción del selector hasta que se demuestre la necesidad del parche.
 */
object EngineOptions {

    data class SwitchWrite(val key: String, val value: String, val hot: Boolean)

    data class Mapping(
        val envOptions: List<String>,
        val switches: List<SwitchWrite>,
        val unsupported: List<String>,
    )

    /** Límites de frame que el motor acepta de verdad (gta4_frame_limiter.h:10-13). */
    val NATIVE_FRAME_LIMITS: Set<Int> = setOf(0, 30, 40, 60, 120)

    /** Valores reales de gta4_resolution_quality (graphics.cpp:236-237). */
    private val QUALITY_KEYS = mapOf(
        QualityLevel.LOW to "rendimiento",
        QualityLevel.MEDIUM to "equilibrada",
        QualityLevel.HIGH to "alta",
        QualityLevel.ULTRA to "nativa",
    )

    /**
     * Escalas dentro de cvars reales (gta4_draw_distance_scale 1.0 = lo que el
     * juego pide; gta4_fog_distance en metros, 0 = los 1500 m del juego;
     * gta4_population_scale 1.0 = todo). Los valores intermedios son decisiones
     * de mapeo de esta integración, sin alterar valores por defecto del motor
     * más allá del selector; su efecto visual se valida en dispositivo
     * (PENDIENTE DE VALIDACIÓN).
     */
    private val DRAW_DISTANCE_SCALE = mapOf(
        QualityLevel.LOW to "0.6",
        QualityLevel.MEDIUM to "0.8",
        QualityLevel.HIGH to "0.9",
        QualityLevel.ULTRA to "1",
    )
    private val FOG_DISTANCE = mapOf(
        QualityLevel.LOW to "500",
        QualityLevel.MEDIUM to "700",
        QualityLevel.HIGH to "900",
        QualityLevel.ULTRA to "0",
    )
    private val POPULATION_SCALE = mapOf(
        QualityLevel.LOW to "0.6",
        QualityLevel.MEDIUM to "0.8",
        QualityLevel.HIGH to "0.9",
        QualityLevel.ULTRA to "1",
    )

    fun build(config: EngineConfig): Mapping {
        val switches = mutableListOf<SwitchWrite>()
        val unsupported = mutableListOf<String>()

        // §7 de la especificación: la degradación automática queda DESACTIVADA por
        // defecto; solo se activa con consentimiento explícito del usuario.
        switches += SwitchWrite("draw_distance_auto", "0", hot = true)
        switches += SwitchWrite("thermal_ceiling", "0", hot = true)
        switches += SwitchWrite("fps_guard", "0", hot = true)

        // Límite de frames: solo límites nativos. Un valor no nativo se convertiría
        // en "sin límite" dentro del motor (gta4_frame_limiter.h:62-65) y no se escribe.
        val frameLimit = config.fpsLimit.value
        if (frameLimit in NATIVE_FRAME_LIMITS) {
            switches += SwitchWrite("frame_limit", frameLimit.toString(), hot = true)
        } else {
            unsupported += "fpsLimit=$frameLimit fuera de los límites nativos " +
                NATIVE_FRAME_LIMITS.joinToString("/")
        }

        // Calidad de resolución (dinámica): clave real quality/gta4_resolution_quality.
        switches += SwitchWrite("quality", QUALITY_KEYS.getValue(config.renderQuality), hot = true)

        // Sombras: interval 0/1 en caliente (gta4_native_shadow_interval). Las
        // diferencias finas (tamaño/cascadas) solo aplican al inicio y se afinan
        // cuando el dispositivo lo valide; el mapeo no inventa granularidad.
        switches += SwitchWrite(
            "shadows",
            if (config.shadows == QualityLevel.LOW) "0" else "1",
            hot = true,
        )

        // Distancia de visión + niebla (cubre el corte; 0 = 1500 m del juego).
        switches += SwitchWrite("draw_distance", DRAW_DISTANCE_SCALE.getValue(config.drawDistance), hot = true)
        switches += SwitchWrite("fog", FOG_DISTANCE.getValue(config.drawDistance), hot = true)

        // Efectos visuales -> densidad de población (la clave real disponible).
        switches += SwitchWrite("density", POPULATION_SCALE.getValue(config.visualEffects), hot = true)

        // Vulkan: AUTO no escribe nada (el motor usa su predeterminado, el driver
        // del sistema); stock y turnip escriben vk_driver (solo al inicio).
        when (config.vulkanBackend) {
            VulkanBackendOption.AUTO -> Unit
            VulkanBackendOption.STOCK_ADRENO ->
                switches += SwitchWrite("vk_driver", "system", hot = false)
            VulkanBackendOption.TURNIP ->
                switches += SwitchWrite("vk_driver", "turnip", hot = false)
            VulkanBackendOption.DISABLED ->
                unsupported += "vulkanBackend=disabled: el motor exige Vulkan 1.2 y no " +
                    "tiene un camino sin Vulkan"
        }

        // Sin clave real en el motor (INTEGRATION_FEASIBILITY.md B6): no se envía.
        unsupported += "textures: el motor no expone una clave de calidad de texturas " +
            "como switch; la opción queda deshabilitada hasta B6"

        // Opciones de arranque env: en C-1 ninguna es necesaria. El launcher ImGui
        // del motor se salta por diseño (no se llama a nativeLauncherStart), y el
        // pad táctil del motor no se empaqueta (es Java del APK del motor), así que
        // GTA4_TOUCH/GTA4_LAUNCHER no aplican en la integración.
        val envOptions = emptyList<String>()

        return Mapping(envOptions = envOptions, switches = switches, unsupported = unsupported)
    }

    /** Opciones env derivadas de una configuración + decisiones fijas de arranque. */
    fun startOptions(config: EngineConfig): List<String> = build(config).envOptions

    /** El valor de FPS que la UI no debe ofrecer (fuera de los límites nativos). */
    fun isSelectable(fpsLimit: FpsLimitOption): Boolean = fpsLimit.value in NATIVE_FRAME_LIMITS
}
