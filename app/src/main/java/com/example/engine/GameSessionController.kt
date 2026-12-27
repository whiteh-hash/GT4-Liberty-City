package com.example.engine

import com.example.data.engine.SwitchWriter
import com.example.data.model.AuditEvent
import com.example.data.model.EngineConfig
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Motivos de cierre que el launcher reporta al bridge. Los códigos 1..15 son el
 * rango que valida `gta4b_shutdown` (ABI v1); su significado es decisión del
 * launcher y aquí se documentan.
 */
enum class ShutdownReason(val code: Int, val label: String) {
    USER_EXIT(1, "Salida solicitada desde la interfaz"),
    BOOT_FAILURE(2, "Fallo durante el arranque del motor"),
    STALLED(3, "El motor dejó de producir frames"),
    INTERNAL_ERROR(4, "Error interno de la sesión de juego"),
    DEVICE_INCOMPATIBLE(5, "Dispositivo por debajo del piso real de API"),
    RETRY(6, "Reinicio solicitado de la sesión"),
}

/** Fase del motor dentro del estado activo de la sesión. */
enum class ActivePhase { RUNNING, PAUSED, BACKGROUNDED }

/**
 * Estados de la sesión de juego. El vocabulario es deliberadamente honesto:
 * [Blocked] describe condiciones esperadas del build actual (sin .so del motor,
 * etapa C-5); [Failed] describe fallos reales con su detalle; [Terminated]
 * distingue un cierre limpio (futuro C-4) de la parte parcial que ejecuta la
 * ABI v1 hoy (congelar + desacoplar, devolviendo ENGINE — nunca se finge éxito).
 */
sealed class GameSessionState {
    object Idle : GameSessionState()

    object Preparing : GameSessionState()

    /**
     * El bridge está cargado y verificado. [bootable] solo es cierto cuando la
     * librería del motor fue dlopen'd (handshake con game_lib_loaded=1);
     * [blockedReason] explica por qué no, cuando no lo es.
     */
    data class Ready(
        val handshake: HandshakeInfo,
        val bootable: Boolean,
        val blockedReason: String?,
    ) : GameSessionState()

    /** Condición esperada que impide TODO arranque en este dispositivo. */
    data class Blocked(val reason: String) : GameSessionState()

    object Starting : GameSessionState()

    /** El hilo guest del motor está vivo. La superficie puede faltar todavía. */
    data class Active(
        val phase: ActivePhase,
        val surfaceAttached: Boolean,
        val startedAtMs: Long,
        val latestStats: FrameStats?,
        val statusText: String?,
    ) : GameSessionState()

    /** Fallo real, con fase y (si aplica) código tipado del bridge. */
    data class Failed(
        val phase: String,
        val error: Gta4EngineError?,
        val reason: String,
    ) : GameSessionState()

    data class ShuttingDown(val reason: ShutdownReason) : GameSessionState()

    data class Terminated(
        val cleanExit: Boolean,
        val reason: ShutdownReason?,
        val detail: String?,
    ) : GameSessionState()
}

/**
 * Máquina de estados de la sesión de juego, pura (sin tipos Android: la
 * superficie se pasa como Any?). Es el UNICO dueño de las transiciones entre
 * pantallas del launcher y el motor; GameHost la alimenta con eventos de
 * ciclo de vida y una corutina de sondeo de 500 ms.
 *
 * Reglas:
 * - Ningún método simula éxito: los códigos del bridge se propagan tal cual.
 * - Los switches de arranque se escriben ANTES de start (la primera lectura
 *   del motor ocurre antes del primer frame; vk_driver SOLO existe como
 *   archivo de arranque, runtime/os/vk_driver.cpp:12-13).
 * - La detección de parada usa la señal real del bridge (sample_count = 0)
 *   SOLO con superficie acoplada y fase RUNNING: pausa y fondo congelan el
 *   motor legítimamente.
 */
class GameSessionController(
    private val engine: Gta4Engine,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    var auditSink: ((AuditEvent) -> Unit)? = null

    private val _state = MutableStateFlow<GameSessionState>(GameSessionState.Idle)
    val state: StateFlow<GameSessionState> = _state.asStateFlow()

    /**
     * Sondeos consecutivos sin frames (a 500 ms cada uno) antes de declarar la
     * parada del motor. 240 sondeos = 120 s: la carga de GTA IV puede tardar
     * minutos y un umbral agresivo sería un falso positivo. Configurable para
     * pruebas; el valor fino se ajusta con el motor real (PENDIENTE DE VALIDACIÓN).
     */
    var stallThresholdPolls: Int = DEFAULT_STALL_POLLS

    private val lock = Any()
    private var surfaceAttached = false
    /**
     * Superficie entregada por GameHost. En el flujo real, surfaceCreated puede
     * dispararse ANTES de que prepare() termine de cargar el bridge: se guarda y
     * se entrega en cuanto el motor está cargado (y re-enviada tras start), sin
     * perderla — el juego se quedaría sin superficie y renderizaría nada.
     */
    private var pendingSurface: Any? = null
    private var zeroSamplePolls = 0

    /** Arranque real posible AHORA (Ready con la librería del motor cargada). */
    val canBoot: Boolean
        get() = (_state.value as? GameSessionState.Ready)?.bootable == true

    private fun audit(message: String, isError: Boolean = false) {
        auditSink?.invoke(
            AuditEvent(
                timestampMs = System.currentTimeMillis(),
                category = "MOTOR",
                message = message,
                isError = isError,
            ),
        )
    }

    /**
     * Carga el bridge y verifica la ABI. Permitido desde Idle, Terminated,
     * Failed y Blocked (reintento explícito); no-op en cualquier otro estado.
     */
    fun prepare() = synchronized(lock) {
        when (_state.value) {
            is GameSessionState.Idle,
            is GameSessionState.Terminated,
            is GameSessionState.Failed,
            is GameSessionState.Blocked,
            -> Unit
            else -> return
        }
        _state.value = GameSessionState.Preparing
        if (!engine.deviceSupported) {
            val reason = "El motor exige Android API $ENGINE_MIN_API o superior (libgta4iv enlaza " +
                "AAudio, disponible desde API 26) y este dispositivo reporta API " +
                "${engine.apiLevel}. El launcher sigue funcionando; el arranque del juego " +
                "queda bloqueado en él."
            audit(reason, isError = true)
            _state.value = GameSessionState.Blocked(reason)
            return
        }
        val result = engine.load()
        val info = result.getOrNull()
        if (result.isFailure || info == null) {
            val reason = result.exceptionOrNull()?.message ?: "Fallo desconocido al cargar el bridge."
            // Un fallo de carga del bridge es un estado Failed real (no esperado).
            _state.value = GameSessionState.Failed(phase = "prepare", error = null, reason = reason)
            return
        }
        if (!info.gameLibLoaded) {
            val reason = "El bridge ABI v1 está verificado, pero ${info.gameLibName} no está " +
                "empaquetada en este build (etapa C-5): sin ella no hay hilo guest ni " +
                "arranque de campaña. El resto del launcher funciona con honestidad."
            audit(reason, isError = true)
            _state.value = GameSessionState.Ready(handshake = info, bootable = false, blockedReason = reason)
            return
        }
        audit("Motor ${info.gameLibName} cargado: sesión lista para arrancar.")
        // Entrega la superficie que llegó antes de la carga (si la hay).
        pendingSurface?.let { engine.setSurface(it) }
        _state.value = GameSessionState.Ready(handshake = info, bootable = true, blockedReason = null)
    }

    /**
     * Escribe los switches de arranque junto al save dir y arranca el motor.
     * Solo actúa desde Ready(bootable=true); cualquier otra llamada es un
     * no-op honesto (no hay arranque fingido).
     */
    fun launch(gameDir: File, saveDir: File, config: EngineConfig) = synchronized(lock) {
        val current = _state.value
        val ready = current as? GameSessionState.Ready
        if (ready == null || !ready.bootable) return
        _state.value = GameSessionState.Starting

        val mapping = EngineOptions.build(config)
        // Opciones sin clave real (texturas) se reportan, no se inventan.
        mapping.unsupported.forEach { audit(it, isError = false) }

        // El motor lee los switches en el PADRE del save dir
        // (rexglue_glue/graphics.cpp:180,416).
        val switchesDir = saveDir.parentFile ?: File(".")
        val writeResult = SwitchWriter(switchesDir).writeAll(mapping.switches.map { it.key to it.value })
        if (writeResult.isFailure) {
            val reason = "No se pudieron escribir los switches de arranque: " +
                (writeResult.exceptionOrNull()?.message ?: "sin detalle")
            audit(reason, isError = true)
            _state.value = GameSessionState.Failed(phase = "start", error = null, reason = reason)
            return
        }

        val result = engine.start(gameDir.absolutePath, saveDir.absolutePath, mapping.envOptions)
        if (result != Gta4EngineError.OK) {
            val reason = "start devolvió ${result.name}: ${engine.lastError() ?: "sin detalle"}"
            audit(reason, isError = true)
            _state.value = GameSessionState.Failed(phase = "start", error = result, reason = reason)
            return
        }
        zeroSamplePolls = 0
        audit("Motor arrancado (gameDir=${gameDir.path}, saveDir=${saveDir.path}).")
        // Re-entrega garantizada tras start: el motor no puede renderizar sin ella.
        pendingSurface?.let { engine.setSurface(it) }
        _state.value = GameSessionState.Active(
            phase = ActivePhase.RUNNING,
            surfaceAttached = surfaceAttached,
            startedAtMs = clockMs(),
            latestStats = null,
            statusText = null,
        )
    }

    /**
     * Acopla la superficie (SurfaceView); null desacopla. Si el bridge aún no
     * está cargado, la superficie queda en buffer y se entrega en
     * [prepare]/[launch] (ver [pendingSurface]).
     */
    fun attachSurface(surface: Any?) = synchronized(lock) {
        surfaceAttached = surface != null
        pendingSurface = surface
        if (engine.loaded && surface != null) engine.setSurface(surface)
        val active = _state.value as? GameSessionState.Active
        if (active != null) _state.value = active.copy(surfaceAttached = surfaceAttached)
    }

    /** Desacopla la superficie (surfaceDestroyed / salida). */
    fun detachSurface() = synchronized(lock) {
        surfaceAttached = false
        pendingSurface = null
        if (engine.loaded) engine.setSurface(null)
        val active = _state.value as? GameSessionState.Active
        if (active != null) _state.value = active.copy(surfaceAttached = false)
    }

    /** El motor pulsa START 200 ms al perder foco si el menú no está abierto. */
    fun onFocus(hasFocus: Boolean) = synchronized(lock) {
        val active = _state.value as? GameSessionState.Active ?: return
        engine.setFocus(hasFocus)
        val newPhase = when {
            hasFocus && active.phase == ActivePhase.PAUSED -> ActivePhase.RUNNING
            !hasFocus && active.phase == ActivePhase.RUNNING -> ActivePhase.PAUSED
            else -> active.phase
        }
        if (newPhase != active.phase) zeroSamplePolls = 0
        _state.value = active.copy(phase = newPhase)
    }

    /** Congelación al ir a segundo plano y descongelación al volver. */
    fun onBackground(background: Boolean) = synchronized(lock) {
        val active = _state.value as? GameSessionState.Active ?: return
        engine.setBackground(background)
        val newPhase = when {
            background -> ActivePhase.BACKGROUNDED
            active.phase == ActivePhase.BACKGROUNDED -> ActivePhase.RUNNING
            else -> active.phase
        }
        if (newPhase != active.phase) zeroSamplePolls = 0
        _state.value = active.copy(phase = newPhase)
    }

    /**
     * Sondeo de 500 ms: telemetría real del bridge (ventana de frames) y texto
     * de estado del motor. Con RUNNING + superficie acoplada, [stallThresholdPolls]
     * sondeos sin muestras se declaran parada (Failed con el detalle).
     */
    fun poll() = synchronized(lock) {
        val active = _state.value as? GameSessionState.Active ?: return
        val stats = engine.pollFrameStats()
        val status = engine.statusText()
        val updated = active.copy(
            latestStats = stats ?: active.latestStats,
            statusText = status ?: active.statusText,
        )
        val hasFrames = (stats?.sampleCount ?: 0) > 0
        if (active.phase == ActivePhase.RUNNING) {
            if (hasFrames) {
                zeroSamplePolls = 0
            } else {
                zeroSamplePolls += 1
                if (zeroSamplePolls >= stallThresholdPolls && active.surfaceAttached) {
                    val seconds = (stallThresholdPolls * POLL_INTERVAL_MS) / 1000L
                    val reason = "El motor lleva ${seconds}s sin producir frames con superficie " +
                        "acoplada (sample_count=0 en ${zeroSamplePolls} sondeos). " +
                        "Último estado del motor: ${updated.statusText ?: "—"}"
                    audit(reason, isError = true)
                    _state.value = GameSessionState.Failed(phase = "runtime", error = null, reason = reason)
                    return
                }
            }
        } else {
            // PAUSA y FONDO congelan el hilo de render legítimamente: no hay
            // frames y eso NO es una parada.
            zeroSamplePolls = 0
        }
        _state.value = updated
    }

    /**
     * Cierre. Nunca finge éxito: con la ABI v1 el bridge ejecuta la parte real
     * disponible (congelar + desacoplar + reset de estado) y devuelve ENGINE
     * hasta que la secuencia completa del hilo guest exista (etapa C-4); eso se
     * reporta como Terminated(cleanExit=false) con el detalle. Si el motor no
     * llegó a cargarse, el cierre es trivialmente limpio y se dice por qué.
     */
    fun requestShutdown(reason: ShutdownReason) = synchronized(lock) {
        val current = _state.value
        if (current is GameSessionState.Terminated || current is GameSessionState.ShuttingDown) return
        if (current is GameSessionState.Idle || current is GameSessionState.Preparing) {
            _state.value = GameSessionState.Terminated(
                cleanExit = true,
                reason = reason,
                detail = "Nada que cerrar: el motor no llegó a arrancar.",
            )
            return
        }
        _state.value = GameSessionState.ShuttingDown(reason)
        if (!engine.loaded) {
            _state.value = GameSessionState.Terminated(
                cleanExit = true,
                reason = reason,
                detail = "El motor no estaba cargado; nada que cerrar.",
            )
            return
        }
        engine.setSurface(null)
        surfaceAttached = false
        pendingSurface = null
        val result = engine.shutdown(reason.code)
        when (result) {
            Gta4EngineError.OK -> _state.value = GameSessionState.Terminated(
                cleanExit = true,
                reason = reason,
                detail = engine.lastError()?.takeIf { it.isNotBlank() },
            )
            Gta4EngineError.ENGINE -> _state.value = GameSessionState.Terminated(
                cleanExit = false,
                reason = reason,
                detail = "El bridge ejecutó la parte disponible del cierre (congelar + " +
                    "desacoplar superficie) y devolvió ENGINE: la secuencia completa del " +
                    "hilo guest es la etapa C-4. ${engine.lastError()?.takeIf { it.isNotBlank() } ?: ""}",
            )
            else -> {
                val detail = "shutdown(${reason.code}) devolvió ${result.name}: ${engine.lastError() ?: "sin detalle"}"
                audit(detail, isError = true)
                _state.value = GameSessionState.Failed(phase = "shutdown", error = result, reason = detail)
            }
        }
    }

    companion object {
        /** Cadencia de sondeo del launcher (INTEGRATION_PLAN.md §1). */
        const val POLL_INTERVAL_MS = 500L

        /** 240 sondeos × 500 ms = 120 s sin frames antes de declarar parada. */
        const val DEFAULT_STALL_POLLS = 240
    }
}
