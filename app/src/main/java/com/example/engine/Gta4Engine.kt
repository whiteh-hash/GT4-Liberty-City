package com.example.engine

import android.os.Build
import com.example.data.model.AuditEvent
import java.nio.ByteBuffer

/**
 * Fachada tipada del motor LibertyDroid. Todo lo que el launcher quiera pedirle
 * al motor pasa por aquí: carga con verificación de ABI (handshake), arranque,
 * opciones calientes, pad, superficie, foco, telemetría y cierre.
 *
 * Reglas de esta fase (C-1): ninguna función sustituye al motor con datos falsos;
 * si el motor no está, los métodos devuelven el error tipado correspondiente y el
 * texto legible en [lastError]. Lo que no puede probarse sin el motor real queda
 * marcado PENDIENTE DE VALIDACIÓN en IMPLEMENTATION_REPORT.md.
 */
class Gta4Engine(
    private val native: EngineNative,
    /** Nivel de API reportado por el dispositivo; visible para los estados honestos de la sesión. */
    val apiLevel: Int = Build.VERSION.SDK_INT,
    private val loadLibrary: (String) -> Unit = System::loadLibrary,
) {
    /** Registro opcional de eventos (p. ej. el audit log existente). */
    var auditSink: ((AuditEvent) -> Unit)? = null

    @Volatile
    private var handshakeInfo: HandshakeInfo? = null

    val loaded: Boolean get() = handshakeInfo != null
    val handshake: HandshakeInfo? get() = handshakeInfo

    /** La compuerta de API se evalúa ANTES de cargar librerías. */
    val deviceSupported: Boolean get() = apiLevel >= ENGINE_MIN_API

    private fun audit(message: String, isError: Boolean = false) {
        auditSink?.invoke(
            AuditEvent(timestampMs = System.currentTimeMillis(), category = "engine", message = message, isError = isError),
        )
    }

    /**
     * Carga libgta4bridge.so, ejecuta el handshake y verifica ABI + símbolos.
     * Devuelve failure con motivo legible en cualquiera de estos casos:
     * API del dispositivo por debajo del piso real del motor (26, AAudio),
     * fallo de carga, desajuste de versión de ABI o símbolos del motor ausentes.
     */
    fun load(gameLibName: String = ENGINE_LIBRARY_DEFAULT): Result<HandshakeInfo> {
        if (loaded) return Result.success(handshakeInfo!!)
        if (!deviceSupported) {
            val reason = "El motor exige Android API $ENGINE_MIN_API o superior " +
                "(libgta4iv enlaza AAudio directamente, disponible desde API 26). " +
                "Este dispositivo reporta API $apiLevel; el launcher sigue funcionando " +
                "pero el juego no puede arrancar en él."
            audit(reason, isError = true)
            return Result.failure(IllegalStateException(reason))
        }
        val loadResult = runCatching { loadLibrary("gta4bridge") }
        if (loadResult.isFailure) {
            val reason = "No se pudo cargar libgta4bridge.so: " +
                (loadResult.exceptionOrNull()?.message ?: "sin detalle")
            audit(reason, isError = true)
            return Result.failure(IllegalStateException(reason, loadResult.exceptionOrNull()))
        }
        // Doble comprobación de ABI a propósito: la constante que reporta la propia
        // librería del bridge y la del buffer de handshake deben coincidir con la
        // que Kotlin conoce, o la compilación está desalineada.
        val bridgeAbi = native.abiVersion()
        if (bridgeAbi != BRIDGE_ABI_VERSION) {
            val reason = "La constante de ABI de libgta4bridge.so reporta v$bridgeAbi y el " +
                "launcher exige v$BRIDGE_ABI_VERSION."
            audit(reason, isError = true)
            return Result.failure(IllegalStateException(reason))
        }
        val buffer = HandshakeBuffer.allocate()
        val handshakeCode = Gta4EngineError.fromCode(native.handshake(buffer))
        if (handshakeCode == Gta4EngineError.INVALID) {
            val reason = "Handshake rechazado por el bridge (buffer inválido)."
            audit(reason, isError = true)
            return Result.failure(IllegalStateException(reason))
        }
        val info = HandshakeBuffer.read(buffer)
        val verdict = AbiCheck.validate(info)
        if (!verdict.ok) {
            audit(verdict.failureReason ?: "Handshake inválido", isError = true)
            return Result.failure(IllegalStateException(verdict.failureReason))
        }
        if (!info.gameLibLoaded) {
            audit(
                "Bridge cargado y ABI v1 verificada, pero la librería del motor " +
                    "(${info.gameLibName}) no está empaquetada en este build; el arranque " +
                    "del juego queda deshabilitado hasta integrarla (etapa C-5).",
                isError = true,
            )
        } else {
            audit(
                "Bridge ABI v1 verificado con ${info.gameLibName}: 7/7 símbolos del motor " +
                    "resueltos por dlsym.",
            )
        }
        handshakeInfo = info
        return Result.success(info)
    }

    private fun requireLoaded(): Gta4EngineError {
        return if (loaded) Gta4EngineError.OK else Gta4EngineError.NOT_LOADED
    }

    /**
     * Arranca el motor. Las opciones ya vienen validadas por [EngineOptions]; el
     * bridge repite la validación (defensa en profundidad) y las une con espacios.
     */
    fun start(gameDir: String, saveDir: String, options: List<String>): Gta4EngineError {
        val preflight = requireLoaded()
        if (preflight != Gta4EngineError.OK) return preflight
        val result = Gta4EngineError.fromCode(
            native.start(gameDir, saveDir, options.toTypedArray()),
        )
        if (result != Gta4EngineError.OK) {
            audit("start falló (${result.name}): ${native.lastError()}", isError = true)
        } else {
            audit("Motor iniciado (gameDir=$gameDir, ${options.size} opciones).")
        }
        return result
    }

    /** Escribe un switch caliente post-arranque; la validación vive en el bridge. */
    fun setOption(key: String, value: String): Gta4EngineError {
        val preflight = requireLoaded()
        if (preflight != Gta4EngineError.OK) return preflight
        val result = Gta4EngineError.fromCode(native.setOption(key, value))
        if (result != Gta4EngineError.OK) {
            audit("set_option $key=$value falló (${result.name}): ${native.lastError()}", isError = true)
        }
        return result
    }

    /** Una muestra por llamada; el launcher encuesta cada 500 ms. */
    fun pollFrameStats(): FrameStats? {
        if (!loaded) return null
        val buffer = FrameStatsBuffer.allocate()
        val code = Gta4EngineError.fromCode(native.getFrameStats(buffer))
        if (code != Gta4EngineError.OK) return null
        return FrameStatsBuffer.read(buffer)
    }

    /**
     * Estado del pad virtual (overlay del launcher). Contrato del motor:
     * botones u16 (bits XAMINPUT_GAMEPAD_*), triggers 0..255, sticks -32768..32767
     * con Y hacia arriba (runtime/os/touch_pad.h). Llamado en cada cambio.
     */
    fun setPad(buttons: Int, leftTrigger: Int, rightTrigger: Int, thumbLx: Int, thumbLy: Int, thumbRx: Int, thumbRy: Int) {
        if (!loaded) return
        native.setPad(buttons, leftTrigger, rightTrigger, thumbLx, thumbLy, thumbRx, thumbRy)
    }

    /** Superficie del juego (SurfaceView); null para desacoplar. */
    fun setSurface(surface: Any?) {
        if (!loaded) return
        native.setSurface(surface)
    }

    /** Pérdida/recuperación de foco: el motor pulsa START 200 ms si hace falta. */
    fun setFocus(focus: Boolean) {
        if (!loaded) return
        native.setFocus(focus)
    }

    /** Congelación segura al ir a segundo plano (probada por el motor). */
    fun setBackground(background: Boolean) {
        if (!loaded) return
        native.setBackground(background)
    }

    /**
     * Cierre (C-4/B4): el bridge congela (background=1), desacopla la superficie
     * y verifica la quiescencia con sondeos acotados del frame counter nativo.
     * Los hilos guest persisten porque XamLoaderTerminateTitle es stub en el
     * motor (imports.cpp:466) y parchearlo está fuera de alcance, así que el
     * resultado verificado es [Gta4EngineError.ENGINE] con la evidencia en
     * [lastError] («cierre congelado y verificado…» o «anomalia real…» si el
     * guest siguió produciendo frames): nunca se finge éxito.
     */
    fun shutdown(reason: Int): Gta4EngineError {
        val preflight = requireLoaded()
        if (preflight != Gta4EngineError.OK) return preflight
        val result = Gta4EngineError.fromCode(native.shutdown(reason))
        audit("shutdown($reason) -> ${result.name}: ${native.lastError()}", isError = result != Gta4EngineError.OK)
        return result
    }

    /** Texto de estado del motor (os::status::Describe()); null sin motor. */
    fun statusText(): String? {
        if (!loaded) return null
        return native.status()
    }

    fun lastError(): String? {
        if (!loaded) return null
        return native.lastError()
    }

    companion object {
        /** Máximo de opciones por arranque; el bridge rechaza más (ABI v1). */
        const val MAX_START_OPTIONS = 64
    }
}

/** Utilidad para construir el ByteBuffer directo que espera el bridge. */
fun newBridgeBuffer(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size)
