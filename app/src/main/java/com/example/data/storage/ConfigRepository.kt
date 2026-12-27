package com.example.data.storage

import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.QualityLevel
import com.example.data.model.VulkanBackendOption
import org.json.JSONObject
import java.io.File

data class ConfigLoadResult(
    val config: EngineConfig,
    val warning: String? = null,
)

class ConfigRepository(private val filesDir: File) {

    private val configFile: File
        get() = File(filesDir, "engine_config.json")

    fun load(): ConfigLoadResult {
        return when (val read = AtomicFileStore.readWithBackupInfo(configFile)) {
            is AtomicReadResult.Missing -> ConfigLoadResult(EngineConfig())
            is AtomicReadResult.Primary -> parseOrRecover(read.content, fromBackup = false)
            is AtomicReadResult.FromBackup -> parseOrRecover(read.content, fromBackup = true, read.reason)
            is AtomicReadResult.Corrupt -> ConfigLoadResult(
                config = EngineConfig(),
                warning = "Configuración dañada (${read.reason}). Se usan valores predeterminados temporalmente.",
            )
        }
    }

    private fun parseOrRecover(raw: String, fromBackup: Boolean, note: String? = null): ConfigLoadResult {
        val parsed = runCatching { decode(raw) }
        if (parsed.isSuccess) {
            return ConfigLoadResult(
                config = parsed.getOrThrow(),
                warning = if (fromBackup) "Se recuperó engine_config.json desde copia .bak. ${note.orEmpty()}" else null,
            )
        }
        if (!fromBackup) {
            val backupRaw = AtomicFileStore.readBackupRaw(configFile)
            if (backupRaw != null) {
                val backupParsed = runCatching { decode(backupRaw) }
                if (backupParsed.isSuccess) {
                    return ConfigLoadResult(
                        config = backupParsed.getOrThrow(),
                        warning = "engine_config.json corrupto; se cargó la copia válida anterior (.bak).",
                    )
                }
            }
        }
        return ConfigLoadResult(
            config = EngineConfig(),
            warning = "No se pudo validar engine_config.json (${parsed.exceptionOrNull()?.message}).",
        )
    }

    fun save(config: EngineConfig): Result<EngineConfig> {
        val stamped = config.copy(
            schemaVersion = EngineConfig.CURRENT_SCHEMA_VERSION,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val json = encode(stamped)
        return AtomicFileStore.writeAtomic(configFile, json).map { stamped }
    }

    fun resetToDefault(): Result<EngineConfig> = save(EngineConfig())

    fun rawFilePath(): String = configFile.absolutePath

    private fun encode(config: EngineConfig): String {
        val obj = JSONObject()
        obj.put("schemaVersion", config.schemaVersion)
        obj.put("borderlessFullscreen", config.borderlessFullscreen)
        obj.put("selectedDisplayModeId", config.selectedDisplayModeId)
        obj.put("fpsLimit", config.fpsLimit.value)
        obj.put("renderQuality", config.renderQuality.key)
        obj.put("shadows", config.shadows.key)
        obj.put("textures", config.textures.key)
        obj.put("visualEffects", config.visualEffects.key)
        obj.put("drawDistance", config.drawDistance.key)
        obj.put("vulkanBackend", config.vulkanBackend.key)
        obj.put("updatedAtEpochMs", config.updatedAtEpochMs)
        return obj.toString(2)
    }

    private fun decode(raw: String): EngineConfig {
        val obj = JSONObject(raw)
        val schema = obj.optInt("schemaVersion", -1)
        if (schema != EngineConfig.CURRENT_SCHEMA_VERSION) {
            error("schemaVersion no compatible: $schema")
        }
        return EngineConfig(
            schemaVersion = schema,
            borderlessFullscreen = obj.optBoolean("borderlessFullscreen", true),
            selectedDisplayModeId = obj.optInt("selectedDisplayModeId", EngineConfig.DISPLAY_MODE_AUTO),
            fpsLimit = FpsLimitOption.fromValue(obj.optInt("fpsLimit", 60)),
            renderQuality = QualityLevel.fromKey(obj.optString("renderQuality", "high")),
            shadows = QualityLevel.fromKey(obj.optString("shadows", "high")),
            textures = QualityLevel.fromKey(obj.optString("textures", "ultra")),
            visualEffects = QualityLevel.fromKey(obj.optString("visualEffects", "high")),
            drawDistance = QualityLevel.fromKey(obj.optString("drawDistance", "ultra")),
            vulkanBackend = VulkanBackendOption.fromKey(obj.optString("vulkanBackend", "auto")),
            updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L),
        )
    }
}
