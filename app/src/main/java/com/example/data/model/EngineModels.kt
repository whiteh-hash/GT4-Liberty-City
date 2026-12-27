package com.example.data.model

enum class QualityLevel(val label: String, val key: String) {
    LOW("Baja", "low"),
    MEDIUM("Media", "medium"),
    HIGH("Alta", "high"),
    ULTRA("Ultra", "ultra");

    companion object {
        fun fromKey(key: String?): QualityLevel =
            entries.firstOrNull { it.key == key } ?: HIGH
    }
}

/**
 * Límites de frame del selector: exactamente los nativos del motor
 * (rexglue_glue/eflc/gta4_frame_limiter.h:10-13: 0/30/40/60/120). 45 NO es
 * nativo: el limitador del motor convertiría ese valor en 0 = sin límite, así
 * que la UI no lo ofrece hasta que se autorice y verifique el parche
 * (decisión del usuario, fase C-1). Un 45 guardado por builds anteriores cae a
 * 60 por fromValue.
 */
enum class FpsLimitOption(val label: String, val value: Int) {
    AUTO("Sin límite", 0),
    FPS_30("30 FPS", 30),
    FPS_40("40 FPS", 40),
    FPS_60("60 FPS", 60),
    FPS_120("120 FPS", 120);

    companion object {
        fun fromValue(value: Int): FpsLimitOption =
            entries.firstOrNull { it.value == value } ?: FPS_60
    }
}

enum class VulkanBackendOption(val label: String, val key: String) {
    AUTO("Activado", "auto"),
    STOCK_ADRENO("Stock Adreno", "stock"),
    TURNIP("Turnip", "turnip"),
    DISABLED("Desactivado", "disabled");

    companion object {
        fun fromKey(key: String?): VulkanBackendOption =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class DisplayModeOption(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
    val label: String,
    val isCurrent: Boolean,
)

data class EngineConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val borderlessFullscreen: Boolean = true,
    val selectedDisplayModeId: Int = DISPLAY_MODE_AUTO,
    val fpsLimit: FpsLimitOption = FpsLimitOption.FPS_60,
    val renderQuality: QualityLevel = QualityLevel.HIGH,
    val shadows: QualityLevel = QualityLevel.HIGH,
    val textures: QualityLevel = QualityLevel.ULTRA,
    val visualEffects: QualityLevel = QualityLevel.HIGH,
    val drawDistance: QualityLevel = QualityLevel.ULTRA,
    val vulkanBackend: VulkanBackendOption = VulkanBackendOption.AUTO,
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val DISPLAY_MODE_AUTO = -1
    }
}

enum class SaveIntegrity(val label: String) {
    VALID("Válido"),
    BACKUP_RECOVERED("Recuperado"),
    CORRUPT("Corrupto"),
    MISSING_HASH("Sin hash"),
}

data class SaveSlot(
    val id: String,
    val title: String,
    val location: String,
    val progressPercent: Float,
    val chapter: String,
    val timestampMs: Long,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val schemaVersion: Int,
    val integrity: SaveIntegrity,
    val source: String,
    val thumbnailVariant: Int = 0,
)

data class BackupEntry(
    val fileName: String,
    val sourceSlotId: String,
    val createdAtMs: Long,
    val sizeBytes: Long,
    val sha256: String,
    val integrity: SaveIntegrity,
)

data class AuditEvent(
    val timestampMs: Long,
    val category: String,
    val message: String,
    val isError: Boolean = false,
)

data class FrameSample(
    val timestampMs: Long,
    val fps: Float,
    val frameTimeMs: Float,
)

data class MetricReading(
    val valueText: String,
    val available: Boolean,
    val source: String,
    val note: String = "",
)

data class TelemetrySnapshot(
    val timestampMs: Long = 0L,
    val currentFps: Float = 0f,
    val fpsText: String = "—",
    val p50Ms: Float = 0f,
    val p95Ms: Float = 0f,
    val p99Ms: Float = 0f,
    val cpu: MetricReading = MetricReading("—", false, "CPU del proceso"),
    val gpu: MetricReading = MetricReading("No disponible", false, "Android SDK"),
    val ram: MetricReading = MetricReading("—", false, "RAM del sistema"),
    val appHeapMb: Float = 0f,
    val batteryTemp: MetricReading = MetricReading("—", false, "Batería"),
    val thermalStatus: MetricReading = MetricReading("—", false, "Térmico"),
    val samples: List<FrameSample> = emptyList(),
)
