package com.example.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Parser del formato REAL de `<carpeta>.xcontent` del motor: XCONTENT_DATA de
 * 308 bytes big-endian (rex/system/xam/content_manager.h:44-77), nombre UTF-16BE
 * en el offset 8, "EPISODIO - MISION - MM/DD/YY HH:MM:SS"
 * (runtime/os/launcher_ui.cpp:387-412).
 */
class XContentReaderTest {

    private fun buildRecord(
        displayName: String,
        fileName: String = "slot_1",
        contentType: Int = XContentReader.CONTENT_TYPE_SAVEDATA,
        deviceId: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun be32(value: Int) {
            out.write((value ushr 24) and 0xFF)
            out.write((value ushr 16) and 0xFF)
            out.write((value ushr 8) and 0xFF)
            out.write(value and 0xFF)
        }
        be32(deviceId)
        be32(contentType)
        val padded = ByteArray(XContentReader.DISPLAY_NAME_BYTES)
        displayName.toByteArray(Charsets.UTF_16BE).copyInto(padded)
        out.write(padded)
        val nameBytes = fileName.toByteArray(Charsets.UTF_8)
        val paddedName = ByteArray(XContentReader.FILE_NAME_BYTES)
        nameBytes.copyInto(paddedName)
        out.write(paddedName)
        out.write(0)
        out.write(0)
        return out.toByteArray()
    }

    @Test
    fun parsesRealStructLayoutAndDisplayName() {
        val record = XContentReader.parse(
            buildRecord("TLAD - Three's a Crowd - 11/24/08 21:36:19", fileName = "slot_1"),
            folderName = "slot_1",
        )
        assertTrue(record != null)
        assertTrue(record!!.structComplete)
        assertEquals(308, record.sizeBytes)
        assertTrue(record.contentTypeMatchesSave)
        assertTrue(record.fileNameMatchesFolder)
        assertEquals("slot_1", record.fileNameInRecord)
        assertEquals("TLAD", record.episode)
        assertEquals("Three's a Crowd", record.mission)
        assertEquals("11/24/08 21:36:19", record.dateTime)
    }

    @Test
    fun gtaIvSaveWithoutEpisodeKeepsWholeNameAsMission() {
        // Un solo separador " - ": el motor conserva el nombre COMPLETO como misión
        // (launcher_ui.cpp:402-406: first == last -> mission = name).
        val record = XContentReader.parse(
            buildRecord("Dealer's Choice - 12/25/08 10:00:00"),
            folderName = "slot_2",
        )
        assertEquals(null, record!!.episode)
        assertEquals("Dealer's Choice - 12/25/08 10:00:00", record.mission)
        assertNull(record.dateTime)
    }

    @Test
    fun plainNameFallsBackToFolderWhenEmpty() {
        val record = XContentReader.parse(buildRecord(""), folderName = "slot_3")
        assertEquals("slot_3", record!!.mission)
        assertNull(record.episode)
    }

    @Test
    fun wrongContentTypeIsReportedNotHidden() {
        val record = XContentReader.parse(
            buildRecord("TLAD - X - 01/01/09 00:00:00", contentType = 0x00001000),
            folderName = "slot_1",
        )
        assertFalse(record!!.contentTypeMatchesSave)
    }

    @Test
    fun shortFileIsRejectedLikeTheEngineDoes() {
        // El motor exige fread(sizeof(XCONTENT_DATA)) completo (xam.cpp:496-500).
        assertNull(XContentReader.parse(ByteArray(4), folderName = "slot_1"))
        val headerOnly = buildRecord("X - Y - 01/01/09 00:00:00")
        val truncated = headerOnly.copyOfRange(0, 100)
        val record = XContentReader.parse(truncated, folderName = "slot_1")
        assertTrue(record != null)
        assertFalse(record!!.structComplete)
    }

    @Test
    fun utf16beDecodeMatchesEngineSemantics() {
        // El motor decodifica hasta el NUL o 128 unidades (launcher_ui.cpp:393-401).
        val record = XContentReader.parse(
            buildRecord("TBOGT - Ballad - 05/05/09 05:05:05"),
            folderName = "slot_4",
        )
        assertEquals("TBOGT", record!!.episode)
        assertEquals("Ballad", record.mission)
        assertEquals("05/05/09 05:05:05", record.dateTime)
    }
}
