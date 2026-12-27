package com.example.data.model

import kotlin.math.max
import kotlin.math.min

enum class ControlId(val defaultLabel: String, val shortCode: String, val shape: ControlShape) {
    MOVE_STICK("Moverse", "MOV", ControlShape.JOYSTICK),
    AIM_PAD("Apuntar", "AIM", ControlShape.CIRCLE),
    FIRE("Disparar", "FIR", ControlShape.CIRCLE),
    JUMP("Saltar", "JMP", ControlShape.CIRCLE),
    CROUCH("Agacharse", "CRC", ControlShape.CIRCLE),
    SPRINT("Correr", "SPR", ControlShape.CIRCLE),
    RELOAD("Recargar", "RLD", ControlShape.CIRCLE),
    VEHICLE("Vehículo", "CAR", ControlShape.CIRCLE),
    WEAPON("Arma", "WPN", ControlShape.PILL),
    PAUSE("Pausa", "II", ControlShape.PILL),
}

enum class ControlShape {
    JOYSTICK,
    CIRCLE,
    PILL,
}

/**
 * Coordinates x/y are normalized [0f..1f] relative to the safe playable area so
 * layouts remain proportional across aspect ratios, resolutions, and cutouts.
 */
data class TouchControlItem(
    val id: ControlId,
    val x: Float,
    val y: Float,
    val scale: Float = 1.0f,
    val opacity: Float = 0.85f,
    val visible: Boolean = true,
) {
    fun clamped(): TouchControlItem = copy(
        x = x.coerceIn(MIN_NORM_MARGIN, MAX_NORM_MARGIN),
        y = y.coerceIn(MIN_NORM_MARGIN, MAX_NORM_MARGIN),
        scale = scale.coerceIn(MIN_SCALE, MAX_SCALE),
        opacity = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY),
    )

    companion object {
        const val MIN_NORM_MARGIN = 0.05f
        const val MAX_NORM_MARGIN = 0.95f
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.75f
        const val MIN_OPACITY = 0.25f
        const val MAX_OPACITY = 1.0f
    }
}

data class TouchPreset(
    val id: String,
    val name: String,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val orientation: String = "landscape",
    val refWidth: Int = 2400,
    val refHeight: Int = 1080,
    val refAspectRatio: Float = 2400f / 1080f,
    val updatedAtMs: Long = 0L,
    val isBuiltIn: Boolean = false,
    val controls: List<TouchControlItem>,
) {
    fun adaptToViewport(targetWidth: Float, targetHeight: Float): List<TouchControlItem> {
        // Coordinates are already normalized in safe-zone [0..1], so we preserve
        // edge anchors while clamping to safe margins for any aspect ratio delta.
        val currentAspect = if (targetHeight > 0f) targetWidth / targetHeight else refAspectRatio
        val aspectDelta = max(0.75f, min(1.35f, refAspectRatio / max(0.5f, currentAspect)))
        return controls.map { item ->
            val adjustedX = if (item.x < 0.5f) {
                (item.x * aspectDelta).coerceIn(TouchControlItem.MIN_NORM_MARGIN, 0.48f)
            } else {
                (1f - ((1f - item.x) * aspectDelta)).coerceIn(0.52f, TouchControlItem.MAX_NORM_MARGIN)
            }
            item.copy(x = adjustedX).clamped()
        }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val DEFAULT_PRESET_ID = "default_liberty_v1"

        fun createDefault(nowMs: Long = System.currentTimeMillis()): TouchPreset = TouchPreset(
            id = DEFAULT_PRESET_ID,
            name = "Táctil Predeterminado",
            schemaVersion = CURRENT_SCHEMA_VERSION,
            orientation = "landscape",
            refWidth = 2400,
            refHeight = 1080,
            refAspectRatio = 2400f / 1080f,
            updatedAtMs = nowMs,
            isBuiltIn = true,
            controls = listOf(
                TouchControlItem(ControlId.MOVE_STICK, x = 0.14f, y = 0.68f, scale = 1.15f, opacity = 0.85f),
                TouchControlItem(ControlId.AIM_PAD, x = 0.72f, y = 0.60f, scale = 0.95f, opacity = 0.75f),
                TouchControlItem(ControlId.FIRE, x = 0.88f, y = 0.50f, scale = 1.15f, opacity = 0.92f),
                TouchControlItem(ControlId.JUMP, x = 0.90f, y = 0.74f, scale = 0.95f, opacity = 0.88f),
                TouchControlItem(ControlId.CROUCH, x = 0.80f, y = 0.82f, scale = 0.88f, opacity = 0.82f),
                TouchControlItem(ControlId.SPRINT, x = 0.25f, y = 0.84f, scale = 0.88f, opacity = 0.82f),
                TouchControlItem(ControlId.RELOAD, x = 0.78f, y = 0.36f, scale = 0.85f, opacity = 0.82f),
                TouchControlItem(ControlId.VEHICLE, x = 0.88f, y = 0.24f, scale = 0.90f, opacity = 0.85f),
                TouchControlItem(ControlId.WEAPON, x = 0.58f, y = 0.16f, scale = 0.90f, opacity = 0.80f),
                TouchControlItem(ControlId.PAUSE, x = 0.50f, y = 0.10f, scale = 0.80f, opacity = 0.75f),
            ),
        )
    }
}

data class ControlGlobalSettings(
    val sensitivityPercent: Int = 50,
    val invertY: Boolean = false,
    val deadZonePercent: Int = 10,
    val showControls: Boolean = true,
    val activePresetId: String = TouchPreset.DEFAULT_PRESET_ID,
)

data class TouchPresetStoreState(
    val settings: ControlGlobalSettings = ControlGlobalSettings(),
    val presets: List<TouchPreset> = listOf(TouchPreset.createDefault(0L)),
    val corruptionWarning: String? = null,
    val recoveredFromBackup: Boolean = false,
) {
    val activePreset: TouchPreset
        get() = presets.firstOrNull { it.id == settings.activePresetId } ?: presets.first()
}
