package com.example.data.engine

import java.io.File

/**
 * Resultado de la inspección REAL de la carpeta de contenido del juego
 * (GTA4_GAME_DIR). Solo hechos observables: nada de promesas sobre qué archivos
 * exige el runtime — esa suficiencia se valida con el motor real en dispositivo
 * (etapa C-5, PENDIENTE DE VALIDACIÓN).
 */
data class GameContentValidation(
    val gameDirPath: String,
    val dirExists: Boolean,
    val topLevelEntries: Int,
    val defaultXexPresent: Boolean,
    val defaultXexSizeBytes: Long,
) {
    /** Hay una carpeta con contenido donde el motor buscará. No garantiza suficiencia. */
    val hasContent: Boolean
        get() = dirExists && topLevelEntries > 0

    fun summary(): String = when {
        hasContent && defaultXexPresent ->
            "Carpeta del juego: $gameDirPath ($topLevelEntries elementos; default.xex presente, " +
                "$defaultXexSizeBytes bytes)."
        hasContent ->
            "Carpeta del juego: $gameDirPath ($topLevelEntries elementos; default.xex NO presente)."
        dirExists ->
            "Carpeta del juego vacía: $gameDirPath. Coloca allí el contenido de la instalación."
        else ->
            "Sin carpeta de juego: $gameDirPath. Será creada al arrancar; coloca allí el contenido de la instalación."
    }
}

/**
 * Inspección honesta de GTA4_GAME_DIR. El único marcador documentado en este
 * repositorio es `default.xex` de la ISO USA (INTEGRATION_FEASIBILITY.md:51);
 * se REPORTA su presencia y tamaño sin afirmar que su presencia baste: el
 * reparto exacto de archivos entre el .so recompilado y el game dir es C-5.
 */
class GameContentValidator(private val gameDir: File) {

    fun validate(): GameContentValidation {
        val xex = File(gameDir, "default.xex")
        return GameContentValidation(
            gameDirPath = gameDir.absolutePath,
            dirExists = gameDir.isDirectory,
            topLevelEntries = if (gameDir.isDirectory) gameDir.listFiles()?.size ?: 0 else 0,
            defaultXexPresent = xex.isFile,
            defaultXexSizeBytes = if (xex.isFile) xex.length() else 0L,
        )
    }
}
