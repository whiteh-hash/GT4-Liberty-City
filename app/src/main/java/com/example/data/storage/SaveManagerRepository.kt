package com.example.data.storage

import com.example.data.model.BackupEntry
import com.example.data.model.SaveIntegrity
import com.example.data.model.SaveSlot
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Manages launcher save-slot metadata files on private storage (filesDir/saves & filesDir/backups).
 * Never fabricates demo saves on first launch: an empty directory stays honestly empty
 * until the user creates an initial campaign snapshot or imports a real JSON save.
 */
class SaveManagerRepository(private val filesDir: File) {

    val savesDir: File get() = File(filesDir, "saves").apply { mkdirs() }
    val backupsDir: File get() = File(filesDir, "backups").apply { mkdirs() }
    val gameDataDir: File get() = File(filesDir, "gamedata").apply { mkdirs() }

    fun listSaves(): List<SaveSlot> {
        val files = savesDir.listFiles { file ->
            file.isFile && file.name.endsWith(".json") && !file.name.endsWith(".bak")
        } ?: emptyArray()
        return files.mapNotNull { file -> parseSaveFile(file) }
            .sortedByDescending { it.timestampMs }
    }

    fun listBackups(): List<BackupEntry> {
        val files = backupsDir.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?: emptyArray()
        return files.map { file ->
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (raw == null) {
                BackupEntry(
                    fileName = file.name,
                    sourceSlotId = "desconocido",
                    createdAtMs = file.lastModified(),
                    sizeBytes = file.length(),
                    sha256 = "",
                    integrity = SaveIntegrity.CORRUPT,
                )
            } else {
                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                val slotId = parsed?.optString("id", "desconocido") ?: "desconocido"
                val savedHash = parsed?.optString("payloadSha256", "").orEmpty()
                val computed = parsed?.optJSONObject("payload")?.let {
                    AtomicFileStore.sha256Hex(it.toString())
                }.orEmpty()
                val integrity = when {
                    parsed == null -> SaveIntegrity.CORRUPT
                    savedHash.isEmpty() -> SaveIntegrity.MISSING_HASH
                    savedHash == computed -> SaveIntegrity.VALID
                    else -> SaveIntegrity.CORRUPT
                }
                BackupEntry(
                    fileName = file.name,
                    sourceSlotId = slotId,
                    createdAtMs = file.lastModified(),
                    sizeBytes = file.length(),
                    sha256 = if (savedHash.isNotEmpty()) savedHash else AtomicFileStore.sha256Hex(raw),
                    integrity = integrity,
                )
            }
        }.sortedByDescending { it.createdAtMs }
    }

    fun createSaveSlot(
        title: String,
        chapter: String,
        location: String,
        progressPercent: Float,
        source: String = "Launcher (estado inicial)",
        thumbnailVariant: Int = 0,
    ): Result<SaveSlot> {
        val id = "slot_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val fileName = "$id.json"
        val target = File(savesDir, fileName)

        val payload = JSONObject().apply {
            put("title", title)
            put("chapter", chapter)
            put("location", location)
            put("progressPercent", progressPercent.coerceIn(0f, 100f).toDouble())
            put("timestampMs", now)
            put("source", source)
            put("thumbnailVariant", thumbnailVariant)
            put("engineState", "pending_native_libertydroid")
        }
        val payloadHash = AtomicFileStore.sha256Hex(payload.toString())
        val envelope = JSONObject().apply {
            put("schemaVersion", SAVE_SCHEMA_VERSION)
            put("id", id)
            put("payloadSha256", payloadHash)
            put("payload", payload)
        }
        return AtomicFileStore.writeAtomic(target, envelope.toString(2)).map {
            SaveSlot(
                id = id,
                title = title,
                location = location,
                progressPercent = progressPercent.coerceIn(0f, 100f),
                chapter = chapter,
                timestampMs = now,
                fileName = fileName,
                sizeBytes = target.length(),
                sha256 = payloadHash,
                schemaVersion = SAVE_SCHEMA_VERSION,
                integrity = SaveIntegrity.VALID,
                source = source,
                thumbnailVariant = thumbnailVariant,
            )
        }
    }

    fun verifyAndLoad(slot: SaveSlot): Result<SaveSlot> {
        val target = File(savesDir, slot.fileName)
        if (!target.exists()) return Result.failure(IllegalStateException("Archivo no encontrado: ${slot.fileName}"))
        val parsed = parseSaveFile(target)
            ?: return Result.failure(IllegalStateException("El archivo ${slot.fileName} está corrupto"))
        if (parsed.integrity == SaveIntegrity.CORRUPT) {
            return Result.failure(IllegalStateException("Integridad SHA-256 fallida en ${slot.fileName}"))
        }
        return Result.success(parsed)
    }

    fun backupSlot(slot: SaveSlot): Result<BackupEntry> {
        val source = File(savesDir, slot.fileName)
        if (!source.exists()) return Result.failure(IllegalStateException("Ranura no existe"))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val backupFile = File(backupsDir, "${slot.id}_$stamp.json")
        return runCatching {
            val content = source.readText(Charsets.UTF_8)
            AtomicFileStore.writeAtomic(backupFile, content).getOrThrow()
            BackupEntry(
                fileName = backupFile.name,
                sourceSlotId = slot.id,
                createdAtMs = backupFile.lastModified(),
                sizeBytes = backupFile.length(),
                sha256 = slot.sha256,
                integrity = slot.integrity,
            )
        }
    }

    fun restoreBackup(backup: BackupEntry): Result<SaveSlot> {
        val source = File(backupsDir, backup.fileName)
        if (!source.exists()) return Result.failure(IllegalStateException("Copia no encontrada"))
        val content = runCatching { source.readText(Charsets.UTF_8) }.getOrElse {
            return Result.failure(it)
        }
        val parsed = runCatching { JSONObject(content) }.getOrElse {
            return Result.failure(IllegalStateException("Copia dañada: JSON inválido"))
        }
        val id = parsed.optString("id", "restored_${UUID.randomUUID().toString().take(6)}")
        val destFile = File(savesDir, "$id.json")
        return AtomicFileStore.writeAtomic(destFile, content).mapCatching {
            parseSaveFile(destFile) ?: error("No se pudo verificar la ranura restaurada")
        }
    }

    fun deleteSlot(slot: SaveSlot): Result<Unit> = runCatching {
        val target = File(savesDir, slot.fileName)
        if (target.exists() && !target.delete()) {
            error("No se pudo eliminar ${slot.fileName}")
        }
        val bak = File(savesDir, "${slot.fileName}.bak")
        if (bak.exists()) bak.delete()
    }

    fun deleteBackup(backup: BackupEntry): Result<Unit> = runCatching {
        val target = File(backupsDir, backup.fileName)
        if (target.exists() && !target.delete()) {
            error("No se pudo eliminar copia ${backup.fileName}")
        }
    }

    fun importSaveJson(rawJson: String, fallbackName: String): Result<SaveSlot> {
        val obj = runCatching { JSONObject(rawJson) }.getOrElse {
            return Result.failure(IllegalArgumentException("JSON inválido: ${it.message}"))
        }
        val payload = obj.optJSONObject("payload")
            ?: return Result.failure(IllegalArgumentException("Falta el nodo 'payload' del esquema de guardado"))
        val id = obj.optString("id", "").ifBlank { "imp_${UUID.randomUUID().toString().take(8)}" }
        val payloadHash = obj.optString("payloadSha256", "").ifBlank {
            AtomicFileStore.sha256Hex(payload.toString())
        }
        val computed = AtomicFileStore.sha256Hex(payload.toString())
        if (obj.has("payloadSha256") && payloadHash != computed) {
            return Result.failure(IllegalStateException("Checksum SHA-256 inválido al importar $fallbackName"))
        }
        val dest = File(savesDir, "$id.json")
        val normalized = JSONObject().apply {
            put("schemaVersion", obj.optInt("schemaVersion", SAVE_SCHEMA_VERSION))
            put("id", id)
            put("payloadSha256", computed)
            put("payload", payload)
        }
        return AtomicFileStore.writeAtomic(dest, normalized.toString(2)).mapCatching {
            parseSaveFile(dest) ?: error("No se pudo leer la ranura importada")
        }
    }

    fun exportSaveJson(slot: SaveSlot): Result<String> = runCatching {
        File(savesDir, slot.fileName).readText(Charsets.UTF_8)
    }

    private fun parseSaveFile(file: File): SaveSlot? {
        val read = AtomicFileStore.readWithBackupInfo(file)
        val raw = when (read) {
            is AtomicReadResult.Primary -> read.content
            is AtomicReadResult.FromBackup -> read.content
            else -> return null
        }
        return runCatching {
            val obj = JSONObject(raw)
            val schema = obj.optInt("schemaVersion", -1)
            val id = obj.optString("id", file.nameWithoutExtension)
            val savedHash = obj.optString("payloadSha256", "")
            val payload = obj.getJSONObject("payload")
            val computed = AtomicFileStore.sha256Hex(payload.toString())
            val integrity = when {
                read is AtomicReadResult.FromBackup -> SaveIntegrity.BACKUP_RECOVERED
                savedHash.isEmpty() -> SaveIntegrity.MISSING_HASH
                savedHash != computed -> SaveIntegrity.CORRUPT
                else -> SaveIntegrity.VALID
            }
            SaveSlot(
                id = id,
                title = payload.optString("title", "Historia Principal"),
                location = payload.optString("location", "Liberty City"),
                progressPercent = payload.optDouble("progressPercent", 0.0).toFloat(),
                chapter = payload.optString("chapter", "Prólogo"),
                timestampMs = payload.optLong("timestampMs", file.lastModified()),
                fileName = file.name,
                sizeBytes = file.length(),
                sha256 = savedHash.ifEmpty { computed },
                schemaVersion = schema,
                integrity = integrity,
                source = payload.optString("source", "Archivo local"),
                thumbnailVariant = payload.optInt("thumbnailVariant", 0),
            )
        }.getOrElse {
            SaveSlot(
                id = file.nameWithoutExtension,
                title = "Archivo dañado (${file.name})",
                location = "Integridad fallida",
                progressPercent = 0f,
                chapter = "—",
                timestampMs = file.lastModified(),
                fileName = file.name,
                sizeBytes = file.length(),
                sha256 = AtomicFileStore.sha256Hex(file.name),
                schemaVersion = -1,
                integrity = SaveIntegrity.CORRUPT,
                source = "Error de lectura",
                thumbnailVariant = 0,
            )
        }
    }

    companion object {
        const val SAVE_SCHEMA_VERSION = 1
    }
}
