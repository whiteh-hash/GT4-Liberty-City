package com.example.data.engine

import com.example.data.model.SaveIntegrity
import com.example.data.model.SaveSlot
import com.example.data.storage.AtomicFileStore
import java.io.File

/**
 * Registro real de un save del motor leído de su save dir (GTA4_SAVE_DIR del
 * launcher: `<filesDir>/save_gta4`). El motor escribe una carpeta por slot más
 * un registro hermano `<slot>.xcontent` (XCONTENT_DATA 308 bytes BE,
 * rex/system/xam/content_manager.h:44-77) y opcionalmente `<slot>.thumbnail`
 * (INTEGRATION_FEASIBILITY.md R12).
 */
data class MotorSaveRecord(
    val folderName: String,
    val xcontentFile: File,
    val record: XContentRecord,
    val folderSizeBytes: Long,
    val hasThumbnail: Boolean,
    val lastModifiedMs: Long,
)

/**
 * Lista los saves REALES que el motor dejó en su save dir, sin ejecutar el
 * juego (R12: `runtime/kernel/xam.cpp:402+`). NO inventa nada:
 * - un registro ilegible (<8 bytes, sin encabezado) no aparece;
 * - un registro sin carpeta hermana no aparece (el motor lo ignoraría igual);
 * - las anomalías legibles (tipo distinto de SAVEDATA, nombre que no coincide
 *   con la carpeta) aparecen marcadas como el motor las marca.
 */
class MotorSaveRepository(private val motorSaveDir: File) {

    fun list(): List<MotorSaveRecord> {
        if (!motorSaveDir.isDirectory) return emptyList()
        val records = mutableListOf<MotorSaveRecord>()
        val entries = motorSaveDir.listFiles() ?: return emptyList()
        for (entry in entries) {
            if (!entry.isFile || !entry.name.endsWith(XCONTENT_SUFFIX)) continue
            val folderName = entry.name.removeSuffix(XCONTENT_SUFFIX)
            if (folderName.isEmpty()) continue
            val folder = File(motorSaveDir, folderName)
            if (!folder.isDirectory) continue
            val bytes = runCatching { entry.readBytes() }.getOrNull() ?: continue
            val record = XContentReader.parse(bytes, folderName) ?: continue
            records += MotorSaveRecord(
                folderName = folderName,
                xcontentFile = entry,
                record = record,
                folderSizeBytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() },
                hasThumbnail = File(motorSaveDir, "$folderName$THUMBNAIL_SUFFIX").isFile,
                lastModifiedMs = entry.lastModified(),
            )
        }
        return records.sortedByDescending { it.lastModifiedMs }
    }

    companion object {
        const val XCONTENT_SUFFIX = ".xcontent"
        const val THUMBNAIL_SUFFIX = ".thumbnail"

        /** Etiqueta honesta de origen para los slots que vienen del motor. */
        const val SOURCE_TAG = "Motor (xcontent)"

        /**
         * Proyección de SOLO LECTURA del registro real al modelo de ranura del
         * launcher, para reutilizar el diseño intacto de «Continuar Partida».
         * Los campos que el formato del motor no trae (progreso) NO se
         * inventan: quedan a cero y la integridad se calcula del registro real.
         */
        fun MotorSaveRecord.toLauncherSlot(): SaveSlot = SaveSlot(
            id = "motor_${record.folderName}",
            title = record.displayName.ifEmpty { record.mission },
            location = record.episode ?: "—",
            progressPercent = 0f,
            chapter = record.dateTime ?: "—",
            timestampMs = lastModifiedMs,
            fileName = record.folderName,
            sizeBytes = folderSizeBytes,
            sha256 = AtomicFileStore.sha256Hex(
                runCatching { xcontentFile.readBytes() }.getOrDefault(ByteArray(0)),
            ),
            schemaVersion = XContentReader.STRUCT_SIZE,
            integrity = if (
                record.structComplete &&
                record.contentTypeMatchesSave &&
                record.fileNameMatchesFolder
            ) {
                SaveIntegrity.VALID
            } else {
                SaveIntegrity.CORRUPT
            },
            source = SOURCE_TAG,
            thumbnailVariant = if (hasThumbnail) 1 else 0,
        )
    }
}
