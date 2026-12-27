package com.example.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Validación y escritura atómica de los switches calientes del motor. */
class SwitchWriterTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun writesExactEngineReadableContent() {
        val writer = SwitchWriter(tempDir.root)
        assertTrue(writer.write("frame_limit", "60").isSuccess)
        assertEquals("60", File(tempDir.root, "frame_limit").readText())
        assertTrue(writer.write("quality", "alta").isSuccess)
        assertEquals("alta", File(tempDir.root, "quality").readText())
        assertTrue(writer.write("draw_distance", "0.9").isSuccess)
        assertEquals("0.9", File(tempDir.root, "draw_distance").readText())
        assertTrue(writer.write("pacing_mode", "A").isSuccess)
        assertEquals("A", File(tempDir.root, "pacing_mode").readText())
    }

    @Test
    fun rejectsFrameLimitsOutsideTheNativeSet() {
        // gta4_frame_limiter.h:62-65 convierte un límite no nativo en 0 = sin límite.
        assertTrue(SwitchWriter.validate("frame_limit", "45")!!.contains("0/30/40/60/120"))
        assertTrue(SwitchWriter.validate("frame_limit", "20")!!.contains("0/30/40/60/120"))
        assertNull(SwitchWriter.validate("frame_limit", "30"))
        assertNull(SwitchWriter.validate("frame_limit", "120"))
        val writer = SwitchWriter(tempDir.root)
        assertTrue(writer.write("frame_limit", "45").isFailure)
        assertTrue(File(tempDir.root, "frame_limit").exists().not())
    }

    @Test
    fun rejectsUnknownKeysAndIllegalCharsets() {
        assertEquals(null, SwitchWriter.validate("quality", "nativa"))
        assertTrue(SwitchWriter.validate("textures", "ultra")?.startsWith("'textures' no es") == true)
        assertTrue(SwitchWriter.validate("vk_driver", "turnip") == null) // arranque, permitido por el writer
        assertTrue(SwitchWriter.validate("density", "0.8x; rm -rf") != null)
        assertTrue(SwitchWriter.validate("density", "0.8 0.9") != null)
        assertTrue(SwitchWriter.validate("quality", "0123456789abcde") == null) // 15 chars ok
        assertTrue(SwitchWriter.validate("quality", "0123456789abcdef") != null) // 16 no cabe en fgets(16)
    }

    @Test
    fun writeAllFailsFastOnFirstInvalidPair() {
        val writer = SwitchWriter(tempDir.root)
        val result = writer.writeAll(listOf("shadows" to "1", "frame_limit" to "45", "density" to "1"))
        assertTrue(result.isFailure)
        assertTrue(File(tempDir.root, "shadows").exists()) // la válida sí se escribió
        assertTrue(File(tempDir.root, "density").exists().not()) // se detuvo en la inválida
    }

    @Test
    fun rotatesBackupOnRewrite() {
        val writer = SwitchWriter(tempDir.root)
        writer.write("frame_limit", "60")
        writer.write("frame_limit", "30")
        assertEquals("30", File(tempDir.root, "frame_limit").readText())
        assertEquals("60", File(tempDir.root, "frame_limit.bak").readText())
    }

    @Test
    fun readsCurrentSwitchValueOrNull() {
        val writer = SwitchWriter(tempDir.root)
        assertNull(writer.read("frame_limit"))
        writer.write("frame_limit", "40")
        assertEquals("40", writer.read("frame_limit"))
        assertNull(writer.read("no_existe"))
    }
}
