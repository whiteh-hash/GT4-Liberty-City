package com.example.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La inspección del contenido del juego debe reportar HECHOS (carpeta,
 * elementos, default.xex) sin declarar suficiencia (C-5): cada afirmación del
 * resumen se verifica contra el sistema de archivos real de la prueba.
 */
class GameContentValidatorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun carpetaInexistenteReportaElHechoYLaRuta() {
        val validation = GameContentValidator(File(tmp.root, "gta4")).validate()
        assertFalse(validation.dirExists)
        assertFalse(validation.hasContent)
        assertEquals(0, validation.topLevelEntries)
        val summary = validation.summary()
        assertTrue(summary.contains("Sin carpeta de juego"))
        assertTrue(summary.contains("gta4"))
    }

    @Test
    fun carpetaVaciaSeReportaComoVacia() {
        val dir = tmp.newFolder("gta4")
        val validation = GameContentValidator(dir).validate()
        assertTrue(validation.dirExists)
        assertFalse(validation.hasContent)
        assertTrue(validation.summary().contains("vacía"))
    }

    @Test
    fun carpetaConContenidoReportaElementosYMarcador() {
        val dir = tmp.newFolder("gta4")
        File(dir, "audio").mkdirs()
        File(dir, "models.txt").writeBytes(ByteArray(10))
        val validation = GameContentValidator(dir).validate()
        assertTrue(validation.hasContent)
        assertEquals(2, validation.topLevelEntries)
        assertFalse(validation.defaultXexPresent)
        assertTrue(validation.summary().contains("2 elementos"))
        assertTrue(validation.summary().contains("default.xex NO presente"))
    }

    @Test
    fun defaultXexPresenteSeReportaConSuTamanioReal() {
        val dir = tmp.newFolder("gta4")
        File(dir, "default.xex").writeBytes(ByteArray(128))
        val validation = GameContentValidator(dir).validate()
        assertTrue(validation.defaultXexPresent)
        assertEquals(128L, validation.defaultXexSizeBytes)
        assertTrue(validation.summary().contains("default.xex presente, 128 bytes"))
    }
}
