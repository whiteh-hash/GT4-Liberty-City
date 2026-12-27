package com.example.data.storage

import com.example.data.model.ControlGlobalSettings
import com.example.data.model.ControlId
import com.example.data.model.TouchControlItem
import com.example.data.model.TouchPreset
import com.example.data.model.TouchPresetStoreState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Versioned atomic persistence for touch control presets and global control settings.
 * Implements Anexo v3.0 Sections C & D:
 * - Multiple named presets with stable IDs
 * - Normalized coordinates validated inside safe bounds
 * - Crash-safe atomic write with .bak backup recovery
 * - Explicit corruption warning (never silently overwrites damaged presets)
 */
class TouchPresetRepository(private val filesDir: File) {

    private val storeFile: File
        get() = File(filesDir, "touch_presets.json")

    fun load(): TouchPresetStoreState {
        return when (val read = AtomicFileStore.readWithBackupInfo(storeFile)) {
            is AtomicReadResult.Missing -> TouchPresetStoreState()
            is AtomicReadResult.Primary -> parseOrRecover(read.content, fromBackup = false)
            is AtomicReadResult.FromBackup -> parseOrRecover(read.content, fromBackup = true, read.reason)
            is AtomicReadResult.Corrupt -> TouchPresetStoreState(
                corruptionWarning = "Archivo de presets dañado: ${read.reason}. Se muestra el layout predeterminado sin sobrescribir.",
            )
        }
    }

    private fun parseOrRecover(
        raw: String,
        fromBackup: Boolean,
        note: String? = null,
    ): TouchPresetStoreState {
        val parsed = runCatching { decodeStore(raw) }
        if (parsed.isSuccess) {
            return parsed.getOrThrow().copy(
                recoveredFromBackup = fromBackup,
                corruptionWarning = if (fromBackup) {
                    "Presets recuperados desde copia válida anterior (.bak). ${note.orEmpty()}"
                } else null,
            )
        }
        if (!fromBackup) {
            val backupRaw = AtomicFileStore.readBackupRaw(storeFile)
            if (backupRaw != null) {
                val backupParsed = runCatching { decodeStore(backupRaw) }
                if (backupParsed.isSuccess) {
                    return backupParsed.getOrThrow().copy(
                        recoveredFromBackup = true,
                        corruptionWarning = "touch_presets.json estaba dañado; se restauró la copia válida (.bak).",
                    )
                }
            }
        }
        return TouchPresetStoreState(
            corruptionWarning = "Preset corrupto o incompatible (${parsed.exceptionOrNull()?.message}). Puedes restaurar el predeterminado manualmente.",
        )
    }

    fun save(state: TouchPresetStoreState): Result<TouchPresetStoreState> {
        val sanitizedPresets = ensureValidPresetList(state.presets)
        val activeId = if (sanitizedPresets.any { it.id == state.settings.activePresetId }) {
            state.settings.activePresetId
        } else {
            sanitizedPresets.first().id
        }
        val cleanState = state.copy(
            settings = state.settings.copy(
                sensitivityPercent = state.settings.sensitivityPercent.coerceIn(10, 200),
                deadZonePercent = state.settings.deadZonePercent.coerceIn(0, 35),
                activePresetId = activeId,
            ),
            presets = sanitizedPresets,
            corruptionWarning = null,
            recoveredFromBackup = false,
        )
        return AtomicFileStore.writeAtomic(storeFile, encodeStore(cleanState)).map { cleanState }
    }

    fun createPreset(
        current: TouchPresetStoreState,
        name: String,
        controls: List<TouchControlItem>,
        refWidth: Int,
        refHeight: Int,
        setActive: Boolean = true,
    ): Result<TouchPresetStoreState> {
        val trimmed = name.trim().ifEmpty { "Preset ${current.presets.size + 1}" }
        val now = System.currentTimeMillis()
        val safeW = refWidth.coerceAtLeast(320)
        val safeH = refHeight.coerceAtLeast(240)
        val newPreset = TouchPreset(
            id = "preset_${UUID.randomUUID().toString().take(8)}",
            name = trimmed,
            schemaVersion = TouchPreset.CURRENT_SCHEMA_VERSION,
            orientation = if (safeW >= safeH) "landscape" else "portrait",
            refWidth = safeW,
            refHeight = safeH,
            refAspectRatio = safeW.toFloat() / safeH.toFloat(),
            updatedAtMs = now,
            isBuiltIn = false,
            controls = controls.map { it.clamped() },
        )
        val updated = current.copy(
            presets = current.presets + newPreset,
            settings = if (setActive) current.settings.copy(activePresetId = newPreset.id) else current.settings,
        )
        return save(updated)
    }

    fun duplicatePreset(current: TouchPresetStoreState, sourceId: String): Result<TouchPresetStoreState> {
        val source = current.presets.firstOrNull { it.id == sourceId }
            ?: return Result.failure(IllegalArgumentException("Preset no encontrado"))
        return createPreset(
            current = current,
            name = "${source.name} (Copia)",
            controls = source.controls,
            refWidth = source.refWidth,
            refHeight = source.refHeight,
            setActive = true,
        )
    }

    fun renamePreset(current: TouchPresetStoreState, presetId: String, newName: String): Result<TouchPresetStoreState> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("El nombre no puede estar vacío"))
        val updated = current.copy(
            presets = current.presets.map {
                if (it.id == presetId) it.copy(name = trimmed, updatedAtMs = System.currentTimeMillis()) else it
            },
        )
        return save(updated)
    }

    fun updatePresetControls(
        current: TouchPresetStoreState,
        presetId: String,
        controls: List<TouchControlItem>,
        refWidth: Int,
        refHeight: Int,
    ): Result<TouchPresetStoreState> {
        val safeW = refWidth.coerceAtLeast(320)
        val safeH = refHeight.coerceAtLeast(240)
        val target = current.presets.firstOrNull { it.id == presetId }
            ?: return Result.failure(IllegalArgumentException("Preset no encontrado"))
        val updatedPreset = target.copy(
            controls = controls.map { it.clamped() },
            refWidth = safeW,
            refHeight = safeH,
            refAspectRatio = safeW.toFloat() / safeH.toFloat(),
            orientation = if (safeW >= safeH) "landscape" else "portrait",
            updatedAtMs = System.currentTimeMillis(),
        )
        return save(
            current.copy(
                presets = current.presets.map { if (it.id == presetId) updatedPreset else it },
                settings = current.settings.copy(activePresetId = updatedPreset.id),
            ),
        )
    }

    fun deletePreset(current: TouchPresetStoreState, presetId: String): Result<TouchPresetStoreState> {
        val target = current.presets.firstOrNull { it.id == presetId }
            ?: return Result.failure(IllegalArgumentException("Preset no encontrado"))
        if (target.isBuiltIn || current.presets.size <= 1) {
            return Result.failure(IllegalStateException("No se puede eliminar el preset predeterminado"))
        }
        val remaining = current.presets.filterNot { it.id == presetId }
        val nextActive = if (current.settings.activePresetId == presetId) {
            remaining.first().id
        } else {
            current.settings.activePresetId
        }
        return save(current.copy(presets = remaining, settings = current.settings.copy(activePresetId = nextActive)))
    }

    fun restoreDefaultLayout(current: TouchPresetStoreState): Result<TouchPresetStoreState> {
        val freshDefault = TouchPreset.createDefault()
        val others = current.presets.filterNot { it.id == TouchPreset.DEFAULT_PRESET_ID }
        return save(
            current.copy(
                presets = listOf(freshDefault) + others,
                settings = current.settings.copy(activePresetId = freshDefault.id),
            ),
        )
    }

    fun storagePath(): String = storeFile.absolutePath

    private fun ensureValidPresetList(presets: List<TouchPreset>): List<TouchPreset> {
        val cleaned = presets.map { preset ->
            val byId = preset.controls.associateBy { it.id }
            val defaultMap = TouchPreset.createDefault(0L).controls.associateBy { it.id }
            val merged = ControlId.entries.map { id ->
                (byId[id] ?: defaultMap.getValue(id)).clamped()
            }
            preset.copy(controls = merged)
        }
        return cleaned.ifEmpty { listOf(TouchPreset.createDefault()) }
    }

    private fun encodeStore(state: TouchPresetStoreState): String {
        val root = JSONObject()
        root.put("schemaVersion", TouchPreset.CURRENT_SCHEMA_VERSION)
        val settingsObj = JSONObject().apply {
            put("sensitivityPercent", state.settings.sensitivityPercent)
            put("invertY", state.settings.invertY)
            put("deadZonePercent", state.settings.deadZonePercent)
            put("showControls", state.settings.showControls)
            put("activePresetId", state.settings.activePresetId)
        }
        root.put("settings", settingsObj)
        val presetsArr = JSONArray()
        state.presets.forEach { preset ->
            val pObj = JSONObject().apply {
                put("id", preset.id)
                put("name", preset.name)
                put("schemaVersion", preset.schemaVersion)
                put("orientation", preset.orientation)
                put("refWidth", preset.refWidth)
                put("refHeight", preset.refHeight)
                put("refAspectRatio", preset.refAspectRatio.toDouble())
                put("updatedAtMs", preset.updatedAtMs)
                put("isBuiltIn", preset.isBuiltIn)
            }
            val cArr = JSONArray()
            preset.controls.forEach { c ->
                cArr.put(
                    JSONObject().apply {
                        put("id", c.id.name)
                        put("x", c.x.toDouble())
                        put("y", c.y.toDouble())
                        put("scale", c.scale.toDouble())
                        put("opacity", c.opacity.toDouble())
                        put("visible", c.visible)
                    },
                )
            }
            pObj.put("controls", cArr)
            presetsArr.put(pObj)
        }
        root.put("presets", presetsArr)
        return root.toString(2)
    }

    private fun decodeStore(raw: String): TouchPresetStoreState {
        val root = JSONObject(raw)
        val schema = root.optInt("schemaVersion", -1)
        if (schema != TouchPreset.CURRENT_SCHEMA_VERSION) {
            error("schemaVersion no compatible: $schema")
        }
        val settingsObj = root.optJSONObject("settings") ?: JSONObject()
        val settings = ControlGlobalSettings(
            sensitivityPercent = settingsObj.optInt("sensitivityPercent", 50).coerceIn(10, 200),
            invertY = settingsObj.optBoolean("invertY", false),
            deadZonePercent = settingsObj.optInt("deadZonePercent", 10).coerceIn(0, 35),
            showControls = settingsObj.optBoolean("showControls", true),
            activePresetId = settingsObj.optString("activePresetId", TouchPreset.DEFAULT_PRESET_ID),
        )
        val presetsArr = root.getJSONArray("presets")
        val presets = mutableListOf<TouchPreset>()
        val defaultsById = TouchPreset.createDefault(0L).controls.associateBy { it.id }

        for (i in 0 until presetsArr.length()) {
            val pObj = presetsArr.getJSONObject(i)
            val id = pObj.getString("id")
            val name = pObj.getString("name")
            val pSchema = pObj.optInt("schemaVersion", TouchPreset.CURRENT_SCHEMA_VERSION)
            if (pSchema != TouchPreset.CURRENT_SCHEMA_VERSION) {
                error("Preset '$name' tiene esquema $pSchema incompatible")
            }
            val refW = pObj.optInt("refWidth", 2400).coerceAtLeast(320)
            val refH = pObj.optInt("refHeight", 1080).coerceAtLeast(240)
            val refAspect = pObj.optDouble("refAspectRatio", refW.toDouble() / refH.toDouble()).toFloat()
            val cArr = pObj.getJSONArray("controls")
            val controlsMap = mutableMapOf<ControlId, TouchControlItem>()
            for (j in 0 until cArr.length()) {
                val cObj = cArr.getJSONObject(j)
                val cid = runCatching { ControlId.valueOf(cObj.getString("id")) }.getOrNull() ?: continue
                controlsMap[cid] = TouchControlItem(
                    id = cid,
                    x = cObj.getDouble("x").toFloat(),
                    y = cObj.getDouble("y").toFloat(),
                    scale = cObj.optDouble("scale", 1.0).toFloat(),
                    opacity = cObj.optDouble("opacity", 0.85).toFloat(),
                    visible = cObj.optBoolean("visible", true),
                ).clamped()
            }
            val fullControls = ControlId.entries.map { cid ->
                controlsMap[cid] ?: defaultsById.getValue(cid)
            }
            presets.add(
                TouchPreset(
                    id = id,
                    name = name,
                    schemaVersion = pSchema,
                    orientation = pObj.optString("orientation", "landscape"),
                    refWidth = refW,
                    refHeight = refH,
                    refAspectRatio = refAspect,
                    updatedAtMs = pObj.optLong("updatedAtMs", 0L),
                    isBuiltIn = pObj.optBoolean("isBuiltIn", id == TouchPreset.DEFAULT_PRESET_ID),
                    controls = fullControls,
                ),
            )
        }
        if (presets.isEmpty()) error("Lista de presets vacía")
        val resolvedActive = if (presets.any { it.id == settings.activePresetId }) {
            settings.activePresetId
        } else {
            presets.first().id
        }
        return TouchPresetStoreState(
            settings = settings.copy(activePresetId = resolvedActive),
            presets = presets,
        )
    }
}
