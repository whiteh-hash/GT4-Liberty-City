package com.example.data.storage

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Crash-resistant atomic file storage using temp-write + fsync + .bak rotation.
 * Never silently deletes a corrupt file; callers receive explicit failure info.
 */
object AtomicFileStore {

    fun writeAtomic(target: File, content: String): Result<Unit> = runCatching {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        val backup = File(target.parentFile, "${target.name}.bak")

        FileOutputStream(temp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            fos.fd.sync()
        }

        if (target.exists() && target.length() > 0L) {
            target.copyTo(backup, overwrite = true)
        }

        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    fun readWithBackupInfo(target: File): AtomicReadResult {
        val backup = File(target.parentFile, "${target.name}.bak")
        if (!target.exists()) {
            return if (backup.exists()) {
                AtomicReadResult.FromBackup(
                    content = backup.readText(Charsets.UTF_8),
                    reason = "Archivo principal ausente; se leyó copia .bak",
                )
            } else {
                AtomicReadResult.Missing
            }
        }
        return try {
            AtomicReadResult.Primary(target.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            if (backup.exists()) {
                runCatching { backup.readText(Charsets.UTF_8) }.fold(
                    onSuccess = {
                        AtomicReadResult.FromBackup(
                            content = it,
                            reason = "Error al leer ${target.name}: ${e.message ?: "fallo E/S"}",
                        )
                    },
                    onFailure = {
                        AtomicReadResult.Corrupt("Archivo y copia .bak ilegibles: ${e.message}")
                    },
                )
            } else {
                AtomicReadResult.Corrupt("Error al leer ${target.name}: ${e.message}")
            }
        }
    }

    fun readBackupRaw(target: File): String? {
        val backup = File(target.parentFile, "${target.name}.bak")
        return if (backup.exists()) runCatching { backup.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))
}

sealed interface AtomicReadResult {
    data class Primary(val content: String) : AtomicReadResult
    data class FromBackup(val content: String, val reason: String) : AtomicReadResult
    data object Missing : AtomicReadResult
    data class Corrupt(val reason: String) : AtomicReadResult
}
