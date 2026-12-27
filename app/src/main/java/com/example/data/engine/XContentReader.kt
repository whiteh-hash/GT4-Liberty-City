package com.example.data.engine

/**
 * Lector de los registros reales de saves del motor: `<carpeta>.xcontent`,
 * hermano de la carpeta del save (runtime/kernel/xam.cpp:402-436
 * ContentRecordPath; el motor los escribe con fwrite de XCONTENT_DATA completo,
 * xam.cpp:496-500).
 *
 * Estructura XCONTENT_DATA (rex/system/xam/content_manager.h:44-77, campos
 * big-endian), 308 bytes:
 *   0..3    device_id (BE u32)
 *   4..7    content_type (BE u32; SAVEDATA = kSavedGame = 0x1, xcontent.h:41)
 *   8..263  display_name_raw: 128 x u16 UTF-16 big-endian
 *   264..305 file_name_raw: char[42]
 *   306..307 padding[2]
 *
 * El nombre mostrado es "EPISODIO - MISION - MM/DD/YY HH:MM:SS"
 * (runtime/os/launcher_ui.cpp:387-412): episodio antes del primer " - ", misión
 * entre el primero y el último " - ", fecha tras el último; si no hay dos
 * separadores, la misión es el nombre completo (o la carpeta si quedó vacío).
 *
 * Este lector NO inventa datos: un registro corto, con content_type distinto de
 * SAVEDATA o cuyo file_name no coincide con la carpeta se marca como el motor lo
 * marca (registro ignorado / fileNameMatchesFolder=false).
 */
data class XContentRecord(
    val folderName: String,
    val sizeBytes: Int,
    val structComplete: Boolean,
    val contentTypeMatchesSave: Boolean,
    val fileNameMatchesFolder: Boolean,
    val fileNameInRecord: String,
    val displayName: String,
    val episode: String?,
    val mission: String,
    val dateTime: String?,
)

object XContentReader {
    const val STRUCT_SIZE = 308
    const val CONTENT_TYPE_SAVEDATA = 0x00000001
    const val OFFSET_CONTENT_TYPE = 4
    const val OFFSET_DISPLAY_NAME = 8
    const val DISPLAY_NAME_BYTES = 256
    const val OFFSET_FILE_NAME = 264
    const val FILE_NAME_BYTES = 42

    /**
     * Parsea un registro. Devuelve null solo si el archivo no alcanza para el
     * encabezado; el resto de anomalías se reportan dentro del propio registro
     * (el motor ignora el registro si el tipo o el nombre no coinciden).
     */
    fun parse(bytes: ByteArray, folderName: String): XContentRecord? {
        if (bytes.size < 8) return null

        val contentType = ((bytes[OFFSET_CONTENT_TYPE].toInt() and 0xFF) shl 24) or
            ((bytes[OFFSET_CONTENT_TYPE + 1].toInt() and 0xFF) shl 16) or
            ((bytes[OFFSET_CONTENT_TYPE + 2].toInt() and 0xFF) shl 8) or
            (bytes[OFFSET_CONTENT_TYPE + 3].toInt() and 0xFF)

        val displayName = if (bytes.size >= OFFSET_DISPLAY_NAME + DISPLAY_NAME_BYTES) {
            decodeUtf16be(bytes, OFFSET_DISPLAY_NAME, DISPLAY_NAME_BYTES)
        } else {
            ""
        }

        val fileNameInRecord = if (bytes.size >= OFFSET_FILE_NAME) {
            val available = minOf(FILE_NAME_BYTES, bytes.size - OFFSET_FILE_NAME)
            val raw = bytes.copyOfRange(OFFSET_FILE_NAME, OFFSET_FILE_NAME + available)
            val nul = raw.indexOf(0)
            val effective = if (nul >= 0) raw.copyOf(nul) else raw
            effective.toString(Charsets.UTF_8)
        } else {
            ""
        }

        val structComplete = bytes.size >= STRUCT_SIZE
        val contentTypeMatchesSave = contentType == CONTENT_TYPE_SAVEDATA
        val fileNameMatchesFolder = fileNameInRecord == folderName &&
            fileNameInRecord.isNotEmpty()

        val (episode, mission, dateTime) = splitDisplayName(displayName, fallback = folderName)

        return XContentRecord(
            folderName = folderName,
            sizeBytes = bytes.size,
            structComplete = structComplete,
            contentTypeMatchesSave = contentTypeMatchesSave,
            fileNameMatchesFolder = fileNameMatchesFolder,
            fileNameInRecord = fileNameInRecord,
            displayName = displayName,
            episode = episode,
            mission = mission,
            dateTime = dateTime,
        )
    }

    private fun decodeUtf16be(bytes: ByteArray, offset: Int, maxLength: Int): String {
        val builder = StringBuilder()
        var index = offset
        val end = minOf(offset + maxLength, bytes.size)
        while (index + 1 < end) {
            val unit = ((bytes[index].toInt() and 0xFF) shl 8) or (bytes[index + 1].toInt() and 0xFF)
            if (unit == 0) break
            when {
                unit < 0xD800 || unit > 0xDFFF -> builder.append(unit.toChar())
                unit in 0xD800..0xDBFF && index + 3 < end -> {
                    val low = ((bytes[index + 2].toInt() and 0xFF) shl 8) or
                        (bytes[index + 3].toInt() and 0xFF)
                    if (low in 0xDC00..0xDFFF) {
                        builder.append(((unit - 0xD800) shl 10 or (low - 0xDC00)) + 0x10000)
                        index += 4
                        continue
                    } else {
                        builder.append(unit.toChar())
                    }
                }
                else -> builder.append(unit.toChar())
            }
            index += 2
        }
        return builder.toString()
    }

    /** Separa "EPISODIO - MISION - MM/DD/YY HH:MM:SS" como launcher_ui.cpp:402-412. */
    internal fun splitDisplayName(name: String, fallback: String): Triple<String?, String, String?> {
        val first = name.indexOf(" - ")
        val last = name.lastIndexOf(" - ")
        if (first == -1 || last == first) {
            val mission = name.ifEmpty { fallback }
            return Triple(null, mission, null)
        }
        val episode = name.substring(0, first)
        val mission = name.substring(first + 3, last)
        val dateTime = name.substring(last + 3)
        return Triple(episode, mission, dateTime)
    }
}
