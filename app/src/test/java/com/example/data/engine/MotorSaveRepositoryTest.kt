package com.example.data.engine

import com.example.data.model.SaveIntegrity
import com.example.data.model.SaveSlot
import com.example.data.storage.AtomicFileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Pruebas del lector de saves REALES del motor (R12): la suita construye
 * registros XCONTENT_DATA byte a byte según el formato documentado
 * (rex/system/xam/content_manager.h:44-77) y comprueba que el repositorio
 * NO invente ni esconda nada.
 */
class MotorSaveRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** XCONTENT_DATA real: 308 bytes BE con display name UTF-16BE y file_name ASCII. */
    private fun xcontentBytes(
        displayName: String,
        fileName: String,
        contentType: Int = XContentReader.CONTENT_TYPE_SAVEDATA,
        size: Int = XContentReader.STRUCT_SIZE,
    ): ByteArray {
        val bytes = ByteArray(size)
        bytes[4] = ((contentType shr 24) and 0xFF).toByte()
        bytes[5] = ((contentType shr 16) and 0xFF).toByte()
        bytes[6] = ((contentType shr 8) and 0xFF).toByte()
        bytes[7] = (contentType and 0xFF).toByte()
        var offset = XContentReader.OFFSET_DISPLAY_NAME
        for (ch in displayName) {
            if (offset + 1 >= XContentReader.OFFSET_DISPLAY_NAME + XContentReader.DISPLAY_NAME_BYTES) break
            bytes[offset] = ((ch.code shr 8) and 0xFF).toByte()
            bytes[offset + 1] = (ch.code and 0xFF).toByte()
            offset += 2
        }
        val fn = fileName.toByteArray(Charsets.US_ASCII)
        fn.copyInto(bytes, XContentReader.OFFSET_FILE_NAME)
        return bytes
    }

    private fun motorDir(): File = File(tmp.root, "save_gta4").apply { mkdirs() }

    private fun writeRealSave(
        dir: File,
        folderName: String,
        displayName: String,
        recordFileName: String = folderName,
        contentType: Int = XContentReader.CONTENT_TYPE_SAVEDATA,
        recordSize: Int = XContentReader.STRUCT_SIZE,
        withThumbnail: Boolean = false,
        lastModified: Long? = null,
    ): ByteArray {
        val folder = File(dir, folderName).apply { mkdirs() }
        File(folder, "savegame.bin").writeBytes(ByteArray(64))
        val bytes = xcontentBytes(displayName, recordFileName, contentType, recordSize)
        val xcontent = File(dir, "$folderName.xcontent")
        xcontent.writeBytes(bytes)
        if (withThumbnail) File(dir, "$folderName.thumbnail").writeBytes(ByteArray(8))
        lastModified?.let { xcontent.setLastModified(it) }
        return bytes
    }

    @Test
    fun listaSavesRealesConEpisodioMisionFechaEIntegridadValida() {
        val dir = motorDir()
        val bytes = writeRealSave(
            dir,
            "SLOT00001",
            "IV - Un Puño Demasiado - 01/02/20 03:04:05",
        )

        val records = MotorSaveRepository(dir).list()
        assertEquals(1, records.size)
        val record = records.single()
        assertEquals("SLOT00001", record.record.folderName)
        assertEquals("IV", record.record.episode)
        assertEquals("Un Puño Demasiado", record.record.mission)
        assertEquals("01/02/20 03:04:05", record.record.dateTime)
        assertEquals(64L, record.folderSizeBytes)
        assertFalse(record.hasThumbnail)

        val slot = with(MotorSaveRepository.Companion) { record.toLauncherSlot() }
        assertEquals("motor_SLOT00001", slot.id)
        assertEquals("IV - Un Puño Demasiado - 01/02/20 03:04:05", slot.title)
        assertEquals("IV", slot.location)
        assertEquals("01/02/20 03:04:05", slot.chapter)
        assertEquals(0f, slot.progressPercent) // el formato no trae progreso: no se inventa
        assertEquals(MotorSaveRepository.SOURCE_TAG, slot.source)
        assertEquals(SaveIntegrity.VALID, slot.integrity)
        assertEquals(AtomicFileStore.sha256Hex(bytes), slot.sha256)
    }

    @Test
    fun registroIlegibleNoAparece() {
        val dir = motorDir()
        val folder = File(dir, "SLOT00002").apply { mkdirs() }
        File(folder, "savegame.bin").writeBytes(ByteArray(8))
        File(dir, "SLOT00002.xcontent").writeBytes(ByteArray(5)) // sin encabezado

        assertTrue(MotorSaveRepository(dir).list().isEmpty())
    }

    @Test
    fun registroSinCarpetaHermanaNoAparece() {
        val dir = motorDir()
        val bytes = xcontentBytes("IV - Mision - 01/02/20 03:04:05", "SLOT00003")
        File(dir, "SLOT00003.xcontent").writeBytes(bytes) // sin carpeta SLOT00003

        assertTrue(MotorSaveRepository(dir).list().isEmpty())
    }

    @Test
    fun tipoDistintoDeSavedataQuedaMarcadoCorrupto() {
        val dir = motorDir()
        writeRealSave(dir, "SLOT00004", "IV - Otra Mision - 01/02/20 05:06:07", contentType = 0x00000002)

        val slot = with(MotorSaveRepository.Companion) {
            MotorSaveRepository(dir).list().single().toLauncherSlot()
        }
        assertEquals(SaveIntegrity.CORRUPT, slot.integrity)
    }

    @Test
    fun nombreQueNoCoincideConLaCarpetaQuedaMarcadoCorrupto() {
        val dir = motorDir()
        writeRealSave(dir, "SLOT00005", "IV - Mision - 01/02/20 05:06:07", recordFileName = "OTRO")

        val slot = with(MotorSaveRepository.Companion) {
            MotorSaveRepository(dir).list().single().toLauncherSlot()
        }
        assertEquals(SaveIntegrity.CORRUPT, slot.integrity)
    }

    @Test
    fun thumbnailYOrdenDescendentePorFecha() {
        val dir = motorDir()
        writeRealSave(dir, "SLOT00006", "IV - Mision Vieja - 01/02/20 05:06:07", lastModified = 1_000L)
        writeRealSave(dir, "SLOT00007", "IV - Mision Nueva - 01/02/20 06:06:07", withThumbnail = true, lastModified = 2_000L)

        val records = MotorSaveRepository(dir).list()
        assertEquals(listOf("SLOT00007", "SLOT00006"), records.map { it.record.folderName })
        assertTrue(records.first().hasThumbnail)
        assertEquals(1, with(MotorSaveRepository.Companion) { records.first().toLauncherSlot() }.thumbnailVariant)
        assertEquals(0, with(MotorSaveRepository.Companion) { records.last().toLauncherSlot() }.thumbnailVariant)
    }

    @Test
    fun directorioInexistenteDevuelveVacio() {
        assertTrue(MotorSaveRepository(File(tmp.root, "noexiste")).list().isEmpty())
    }
}
