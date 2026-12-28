package com.example.data.engine

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.ArrayDeque

/**
 * Captura del registro REAL del motor dentro del propio proceso del launcher.
 *
 * Cómo funciona: `libgta4iv.so` escribe su log en logcat con el tag "gta4"
 * (runtime/os/logger.cpp:25) desde ESTE MISMO proceso, y en Android 10+ una app
 * sin READ_LOGS puede leer logcat pero SOLO las líneas de su propio uid. Así que
 * `logcat --pid=<pid> <tags>` nos da exactamente el log del motor, sin adb y sin
 * permisos especiales. Las líneas que el capturador necesita ver para el
 * diagnóstico de pantalla negra son las que el motor emite en la init de GPU:
 *   - "gpu: ..."  (gpu_probe.cpp: la GPU del sistema, su Vulkan y lo que falta)
 *   - "vk-driver: ..." (vk_driver.cpp: qué driver se eligió y por qué)
 *   - los avisos del renderizador al crear el dispositivo/swapchain
 * Se añaden DEBUG/libc (segfaults nativos) y AndroidRuntime/System.err.
 *
 * Honradez: si logcat no está disponible o muere, se registra una línea que lo
 * dice — nunca se finge una captura vacía "porque sí". El buffer es un anillo
 * acotado (memoria fija) y `stop()` conserva las líneas para la pantalla de
 * diagnóstico y para el volcado a archivo.
 */
class EngineLogCapture(
    /** Tags del motor y de fallos nativos; el resto del log del sistema no llega. */
    private val tags: List<String> = listOf("gta4", "DEBUG", "libc", "AndroidRuntime", "System.err"),
    /** Anillo acotado: 4000 líneas ≈ unos minutos de init del motor. */
    private val maxLines: Int = 4000,
    /** Inyectable para pruebas: el pid cuyo log se quiere leer. */
    private val pidProvider: () -> Int = { android.os.Process.myPid() },
) {

    private val lock = Any()
    private val lines = ArrayDeque<String>(maxLines)
    private var process: Process? = null
    private var readerThread: Thread? = null
    private var startedAtMs: Long = 0
    private var droppedLines = 0

    val isRunning: Boolean
        get() = synchronized(lock) { process != null }

    val lineCount: Int
        get() = synchronized(lock) { lines.size }

    /**
     * Arranca la captura ( limpia el buffer anterior: cada sesión nueva es una
     * captura nueva). Idempotente.
     */
    fun start() {
        synchronized(lock) {
            if (process != null) return
            lines.clear()
            droppedLines = 0
            startedAtMs = System.currentTimeMillis()
            val pid = pidProvider()
            val args = mutableListOf(
                "logcat",
                "--pid=$pid",
                "-v",
                "brief",
                "*:S",
            )
            tags.forEach { args.add("$it:V") }
            try {
                val p = ProcessBuilder(args).redirectErrorStream(true).start()
                process = p
                val t = Thread({ readLoop(p) }, "engine-log-capture")
                t.isDaemon = true
                t.start()
                readerThread = t
                lines.addLast("[captura] iniciada ${nowText()} (pid $pid, tags: ${tags.joinToString(",")})")
                trimLocked()
            } catch (e: Exception) {
                process = null
                readerThread = null
                lines.addLast("[captura] FALLO al abrir logcat: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
            }
        }
    }

    /**
     * Detiene la captura conservando lo capturado. Devuelve el número de
     * líneas retenidas. Idempotente.
     */
    fun stop(): Int {
        synchronized(lock) {
            val p = process ?: return lines.size
            process = null
            try {
                p.destroy()
            } catch (_: Exception) {
            }
            readerThread?.let { try { it.join(1000) } catch (_: InterruptedException) {} }
            readerThread = null
            lines.addLast("[captura] detenida ${nowText()}")
            return lines.size
        }
    }

    /** Copia consistente de las líneas capturadas hasta ahora. */
    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    /** Borra el buffer (no detiene la captura). */
    fun clear() = synchronized(lock) { lines.clear(); droppedLines = 0 }

    /**
     * Vuelca a archivo: cabecera con el contexto que pasa el llamador + las
     * líneas. Nunca lanza: devuelve Result para que la UI lo muestre tal cual.
     */
    fun dumpTo(file: File, headerLines: List<String>): Result<File> = runCatching {
        val snapshot = synchronized(lock) { lines.toList() }
        file.parentFile?.mkdirs()
        file.bufferedWriter().use { w ->
            headerLines.forEach { w.writeLine(it) }
            w.writeLine("---- log capturado (el motor escribe con tag gta4; DEBUG/libc = fallos nativos) ----")
            snapshot.forEach { w.writeLine(it) }
        }
        file
    }

    private fun readLoop(p: Process) {
        try {
            BufferedReader(InputStreamReader(p.inputStream), 8 * 1024).useLines { seq ->
                seq.forEach { line ->
                    synchronized(lock) {
                        lines.addLast(line)
                        trimLocked()
                    }
                }
            }
        } catch (_: Exception) {
        }
        // El stream se cerró: o lo detuvo stop() o logcat murió solo. Si sigue
        // marcado como activo, fue lo segundo y se deja dicho.
        synchronized(lock) {
            if (process === p) {
                process = null
                lines.addLast("[captura] logcat terminó solo ${nowText()} (código ${runCatching { p.waitFor() }.getOrDefault(-1)}); la captura se cortó aquí")
            }
        }
    }

    private fun trimLocked() {
        while (lines.size > maxLines) {
            lines.removeFirst()
            droppedLines++
        }
        if (droppedLines > 0 && lines.isNotEmpty()) {
            // Aviso una sola vez por encima: el siguiente addLast lo empuja.
            // Se reescribe el marcador solo cuando crece por miles.
            if (droppedLines % 1000 == 0) {
                lines.addLast("[captura] buffer lleno: $droppedLines líneas antiguas descartadas")
            }
        }
    }

    private fun nowText(): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    private fun java.io.Writer.writeLine(s: String) {
        write(s)
        write('\n'.code)
    }
}
