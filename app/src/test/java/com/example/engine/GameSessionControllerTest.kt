package com.example.engine

import com.example.data.model.AuditEvent
import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.VulkanBackendOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

/**
 * Pruebas de la máquina de estados de la sesión de juego (etapa C-2, gate del
 * INTEGRATION_PLAN.md §5: "pruebas de máquina de estados con fake engine").
 * El sustituto tipado de [EngineNative] prueba la LÓGICA del controlador; el
 * bridge nativo se prueba en host (bridge/tests/) y el runtime real en
 * dispositivo queda PENDIENTE DE VALIDACIÓN (C-5/C-6).
 */
class GameSessionControllerTest {

    /** Sustituto tipado de EngineNative: graba llamadas y configura respuestas. */
    private class FakeEngineNative(
        var gameLibLoaded: Boolean = true,
        var startResult: Int = Gta4EngineError.OK.code,
        var shutdownResult: Int = Gta4EngineError.ENGINE.code,
        var stats: FrameStats? = null,
        var statusText: String? = "kernel montado",
        var lastErrorText: String? = "sin errores",
    ) : EngineNative {
        var libraryLoads = mutableListOf<String>()
        var starts = mutableListOf<Triple<String, String, List<String>>>()
        var surfaces = mutableListOf<Any?>()
        var focusValues = mutableListOf<Boolean>()
        var backgroundValues = mutableListOf<Boolean>()
        var shutdownCalls = mutableListOf<Int>()
        var statPolls = 0

        override fun abiVersion(): Int = BRIDGE_ABI_VERSION

        override fun handshake(buffer: ByteBuffer): Int {
            buffer.putInt(0, BRIDGE_ABI_VERSION)
            buffer.putInt(4, Gta4bSymbols.REQUIRED_MASK)
            buffer.put(8, if (gameLibLoaded) 1 else 0)
            val name = if (gameLibLoaded) ENGINE_LIBRARY_DEFAULT else ""
            buffer.position(12)
            buffer.put(name.toByteArray(Charsets.UTF_8).copyOf(40))
            buffer.position(0)
            return Gta4EngineError.OK.code
        }

        override fun start(gameDir: String, saveDir: String, options: Array<String>): Int {
            starts.add(Triple(gameDir, saveDir, options.toList()))
            return startResult
        }

        override fun setOption(key: String, value: String): Int = Gta4EngineError.OK.code

        override fun getFrameStats(buffer: ByteBuffer): Int {
            statPolls++
            val current = stats ?: return Gta4EngineError.NOT_LOADED.code
            FrameStatsBuffer.writeForTest(
                buffer,
                sampleCount = current.sampleCount,
                timestampMs = current.timestampMs,
                fps = current.fps,
                longestMs = current.longestMs,
                avgMs = current.avgMs,
                p50Ms = current.p50Ms,
                p95Ms = current.p95Ms,
                p99Ms = current.p99Ms,
                worstMs = current.worstMs,
            )
            return Gta4EngineError.OK.code
        }

        override fun setPad(
            buttons: Int,
            leftTrigger: Int,
            rightTrigger: Int,
            thumbLx: Int,
            thumbLy: Int,
            thumbRx: Int,
            thumbRy: Int,
        ) = Unit

        override fun setSurface(surface: Any?) {
            surfaces.add(surface)
        }

        override fun setFocus(focus: Boolean) {
            focusValues.add(focus)
        }

        override fun setBackground(background: Boolean) {
            backgroundValues.add(background)
        }

        override fun shutdown(reason: Int): Int {
            shutdownCalls.add(reason)
            return shutdownResult
        }

        override fun status(): String? = statusText
        override fun lastError(): String? = lastErrorText
    }

    private class RecordingLoader : (String) -> Unit {
        val loaded = mutableListOf<String>()
        override fun invoke(name: String) {
            loaded.add(name)
        }
    }

    @get:Rule
    val tmp = TemporaryFolder()

    private fun bootableController(
        native: FakeEngineNative = FakeEngineNative(),
        apiLevel: Int = 34,
    ): Pair<GameSessionController, FakeEngineNative> {
        val engine = Gta4Engine(native, apiLevel = apiLevel, loadLibrary = RecordingLoader())
        return GameSessionController(engine) to native
    }

    private fun launchRunning(
        controller: GameSessionController,
        native: FakeEngineNative,
        saveDir: File,
        config: EngineConfig = EngineConfig(),
    ) {
        controller.prepare()
        controller.launch(File("/gamedata/gta4"), saveDir, config)
    }

    private fun readSwitch(saveDir: File, key: String): String? =
        File(saveDir.parentFile, key).takeIf { it.exists() }?.readText()?.trim()

    private fun statsWith(sampleCount: Int): FrameStats = FrameStats(
        sampleCount = sampleCount,
        timestampMs = 1_700_000_000_000L,
        fps = if (sampleCount > 0) 59.0f else 0f,
        longestMs = 17.2f,
        avgMs = 16.8f,
        p50Ms = 16.7f,
        p95Ms = 18.1f,
        p99Ms = 19.0f,
        worstMs = 21.3f,
    )

    // ---- prepare ---------------------------------------------------------------

    @Test
    fun prepareSinMotorEmpaquetadoQuedaReadyNoBootableConMotivo() {
        val (controller, native) = bootableController(FakeEngineNative(gameLibLoaded = false))
        controller.prepare()
        val state = controller.state.value as GameSessionState.Ready
        assertFalse(state.bootable)
        assertNotNull(state.blockedReason)
        assertTrue(state.blockedReason!!.contains("C-5"))
        assertFalse(controller.canBoot)
        // El bridge SÍ se cargó (RecordingLoader) y el handshake devolvió la
        // sonda honesta con game_lib_loaded=0.
        assertEquals("", state.handshake.gameLibName)
    }

    @Test
    fun prepareConMotorArrancaGateYInformaListo() {
        val (controller, _) = bootableController()
        controller.prepare()
        val state = controller.state.value as GameSessionState.Ready
        assertTrue(state.bootable)
        assertNull(state.blockedReason)
        assertEquals(ENGINE_LIBRARY_DEFAULT, state.handshake.gameLibName)
        assertTrue(controller.canBoot)
    }

    @Test
    fun prepareBloqueaApiInferiorAlPisoRealSinCargarLibreria() {
        val loader = RecordingLoader()
        val engine = Gta4Engine(FakeEngineNative(), apiLevel = 25, loadLibrary = loader)
        val controller = GameSessionController(engine)
        controller.prepare()
        val state = controller.state.value as GameSessionState.Blocked
        assertTrue(state.reason.contains("API 26"))
        assertTrue(state.reason.contains("API 25"))
        assertTrue(loader.loaded.isEmpty()) // la compuerta actúa ANTES de cargar
        assertFalse(controller.canBoot)
    }

    @Test
    fun prepareDesdeTerminadoRearmaLaSesion() {
        val (controller, native) = bootableController()
        controller.prepare()
        controller.requestShutdown(ShutdownReason.USER_EXIT)
        assertTrue(controller.state.value is GameSessionState.Terminated)
        controller.prepare()
        assertTrue((controller.state.value as GameSessionState.Ready).bootable)
        assertEquals(1, native.shutdownCalls.size)
    }

    // ---- launch ----------------------------------------------------------------

    @Test
    fun launchEscribeSwitchesDeArranqueEnElPadreDelSaveDirYArranca() {
        val (controller, native) = bootableController()
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)

        // Switches calientes del EngineConfig por defecto (fpsLimit=60, quality=HIGH,
        // shadows=HIGH, drawDistance=ULTRA, effects=HIGH, vulkan=AUTO).
        assertEquals("60", readSwitch(saveDir, "frame_limit"))
        assertEquals("alta", readSwitch(saveDir, "quality"))
        assertEquals("1", readSwitch(saveDir, "shadows"))
        assertEquals("1", readSwitch(saveDir, "draw_distance"))
        assertEquals("0", readSwitch(saveDir, "fog"))
        assertEquals("0.9", readSwitch(saveDir, "density"))
        // Degradación automática SIEMPRE a 0 (§7 de la especificación).
        assertEquals("0", readSwitch(saveDir, "draw_distance_auto"))
        assertEquals("0", readSwitch(saveDir, "thermal_ceiling"))
        assertEquals("0", readSwitch(saveDir, "fps_guard"))
        // AUTO no escribe vk_driver (el motor usa su predeterminado).
        assertNull(readSwitch(saveDir, "vk_driver"))

        val start = native.starts.single()
        assertEquals("/gamedata/gta4", start.first)
        assertEquals(saveDir.absolutePath, start.second)
        assertEquals(emptyList<String>(), start.third) // envOptions vacías en C-2

        val state = controller.state.value as GameSessionState.Active
        assertEquals(ActivePhase.RUNNING, state.phase)
    }

    @Test
    fun launchEscribeVkDriverSoloCuandoElSelectorLoPide() {
        val (controller, native) = bootableController()
        val saveDir = tmp.newFolder("save_gta4")
        val config = EngineConfig(
            fpsLimit = FpsLimitOption.FPS_30,
            vulkanBackend = VulkanBackendOption.STOCK_ADRENO,
        )
        launchRunning(controller, native, saveDir, config)
        assertEquals("system", readSwitch(saveDir, "vk_driver"))
        assertEquals("30", readSwitch(saveDir, "frame_limit"))
    }

    @Test
    fun launchSinLibDelMotorEsNoOpHonesto() {
        val (controller, native) = bootableController(FakeEngineNative(gameLibLoaded = false))
        controller.prepare()
        val saveDir = tmp.newFolder("save_gta4")
        controller.launch(File("/gamedata/gta4"), saveDir, EngineConfig())
        assertTrue(controller.state.value is GameSessionState.Ready)
        assertTrue(native.starts.isEmpty())
        assertNull(readSwitch(saveDir, "frame_limit"))
    }

    @Test
    fun launchDesdeIdleEsNoOp() {
        val (controller, native) = bootableController()
        val saveDir = tmp.newFolder("save_gta4")
        controller.launch(File("/gamedata/gta4"), saveDir, EngineConfig())
        assertTrue(controller.state.value is GameSessionState.Idle)
        assertTrue(native.starts.isEmpty())
    }

    @Test
    fun launchFallaSinArrancarSiLaEscrituraDeSwitchesFalla() {
        val (controller, native) = bootableController()
        // El padre del save dir es un ARCHIVO: la escritura de switches falla (IO).
        val bloqueo = tmp.newFile("bloqueo")
        val saveDir = File(bloqueo, "save_gta4")
        controller.prepare()
        controller.launch(File("/gamedata/gta4"), saveDir, EngineConfig())
        val state = controller.state.value as GameSessionState.Failed
        assertEquals("start", state.phase)
        assertTrue(state.reason.contains("switches"))
        assertTrue(native.starts.isEmpty())
    }

    @Test
    fun launchFallaConCodigoTipadoSiStartRechaza() {
        val (controller, native) = bootableController(
            FakeEngineNative(startResult = Gta4EngineError.INVALID.code),
        )
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        val state = controller.state.value as GameSessionState.Failed
        assertEquals("start", state.phase)
        assertEquals(Gta4EngineError.INVALID, state.error)
        assertTrue(state.reason.contains("INVALID"))
    }

    // ---- superficie ------------------------------------------------------------

    @Test
    fun superficieCreadaAntesDeCargarSeEntregaCuandoElBridgeEstaListo() {
        val (controller, native) = bootableController()
        val marker = Any()
        // Caso REAL de GameHost: surfaceCreated puede dispararse ANTES de que
        // prepare() termine. El controlador la guarda en buffer y la entrega en
        // cuanto el bridge está cargado (y la re-entrega tras start): si se
        // perdiera, el juego renderizaría en nada.
        controller.attachSurface(marker)
        assertTrue(native.surfaces.isEmpty()) // el motor aún no está cargado: en buffer

        controller.prepare()
        assertEquals(listOf<Any?>(marker), native.surfaces) // entregada tras la carga

        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        assertTrue((controller.state.value as GameSessionState.Active).surfaceAttached)

        controller.detachSurface()
        assertEquals(null, native.surfaces.last())
        assertFalse((controller.state.value as GameSessionState.Active).surfaceAttached)
    }

    @Test
    fun superficieAcopladaTrasLaCargaSeReenviaFielmente() {
        val (controller, native) = bootableController()
        controller.prepare()
        val marker = Any()
        controller.attachSurface(marker)
        assertEquals(listOf<Any?>(marker), native.surfaces)

        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        assertTrue((controller.state.value as GameSessionState.Active).surfaceAttached)

        controller.detachSurface()
        assertEquals(null, native.surfaces.last())
        assertFalse((controller.state.value as GameSessionState.Active).surfaceAttached)
    }

    // ---- foco y fondo ----------------------------------------------------------

    @Test
    fun focoYFondoTransicionFasesYReenvianAlMotor() {
        val (controller, native) = bootableController()
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)

        controller.onFocus(false)
        assertEquals(ActivePhase.PAUSED, (controller.state.value as GameSessionState.Active).phase)
        assertEquals(listOf(false), native.focusValues)

        controller.onFocus(true)
        assertEquals(ActivePhase.RUNNING, (controller.state.value as GameSessionState.Active).phase)

        controller.onBackground(true)
        assertEquals(ActivePhase.BACKGROUNDED, (controller.state.value as GameSessionState.Active).phase)
        assertEquals(listOf(true), native.backgroundValues)

        controller.onBackground(false)
        assertEquals(ActivePhase.RUNNING, (controller.state.value as GameSessionState.Active).phase)
    }

    // ---- poll ------------------------------------------------------------------

    @Test
    fun pollActualizaStatsYStatusRealesDelBridge() {
        val (controller, native) = bootableController(FakeEngineNative(stats = statsWith(15)))
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        controller.poll()
        val state = controller.state.value as GameSessionState.Active
        assertEquals(15, state.latestStats?.sampleCount)
        assertEquals(59.0f, state.latestStats?.fps)
        assertEquals("kernel montado", state.statusText)
    }

    @Test
    fun pollEnPausaNuncaDeclaraParadaAunqueNoHayaFrames() {
        val (controller, native) = bootableController(FakeEngineNative(stats = statsWith(0)))
        controller.stallThresholdPolls = 2
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        controller.onFocus(false)
        repeat(5) { controller.poll() }
        assertEquals(ActivePhase.PAUSED, (controller.state.value as GameSessionState.Active).phase)
    }

    @Test
    fun pollDeclaraParadaTrasElUmbralSoloConSuperficieAcoplada() {
        val (controller, native) = bootableController(FakeEngineNative(stats = statsWith(0)))
        val events = mutableListOf<AuditEvent>()
        controller.auditSink = { events.add(it) }
        controller.stallThresholdPolls = 3
        controller.attachSurface(Any())
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)

        repeat(2) { controller.poll() }
        assertTrue(controller.state.value is GameSessionState.Active) // aún no

        controller.poll()
        val state = controller.state.value as GameSessionState.Failed
        assertEquals("runtime", state.phase)
        assertTrue(state.reason.contains("sin producir frames"))
        assertTrue(events.any { it.isError })
    }

    @Test
    fun pollSinSuperficieAcopladaNoDeclaraParada() {
        val (controller, native) = bootableController(FakeEngineNative(stats = statsWith(0)))
        controller.stallThresholdPolls = 2
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        repeat(5) { controller.poll() }
        assertTrue(controller.state.value is GameSessionState.Active)
    }

    @Test
    fun pollConFramesReiniciaElContadorDeParada() {
        val (controller, native) = bootableController(FakeEngineNative(stats = statsWith(0)))
        controller.stallThresholdPolls = 3
        controller.attachSurface(Any())
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)

        controller.poll()
        controller.poll()
        // El motor vuelve a producir frames: la parada se descarta.
        native.stats = statsWith(12)
        controller.poll()
        controller.poll()
        controller.poll()
        assertTrue(controller.state.value is GameSessionState.Active)
    }

    // ---- shutdown --------------------------------------------------------------

    @Test
    fun shutdownDesdeRunningReportaCierreParcialHonestoAbiV1() {
        val (controller, native) = bootableController(
            FakeEngineNative(shutdownResult = Gta4EngineError.ENGINE.code),
        )
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)

        controller.requestShutdown(ShutdownReason.USER_EXIT)
        val state = controller.state.value as GameSessionState.Terminated
        assertFalse(state.cleanExit) // la secuencia completa es C-4; nunca se finge
        assertEquals(ShutdownReason.USER_EXIT, state.reason)
        assertTrue(state.detail!!.contains("C-4"))
        assertEquals(listOf(1), native.shutdownCalls)
        assertEquals(null, native.surfaces.last()) // superficie desacoplada
        assertFalse(controller.canBoot)
    }

    @Test
    fun shutdownConSecuenciaFuturaOkTerminaLimpio() {
        val (controller, native) = bootableController(
            FakeEngineNative(shutdownResult = Gta4EngineError.OK.code),
        )
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        controller.requestShutdown(ShutdownReason.USER_EXIT)
        val state = controller.state.value as GameSessionState.Terminated
        assertTrue(state.cleanExit)
        assertEquals(listOf(1), native.shutdownCalls)
    }

    @Test
    fun shutdownDesdeIdleEsCierreLimpioTrivial() {
        val (controller, native) = bootableController()
        controller.requestShutdown(ShutdownReason.USER_EXIT)
        val state = controller.state.value as GameSessionState.Terminated
        assertTrue(state.cleanExit)
        assertTrue(state.detail!!.contains("no llegó a arrancar"))
        assertTrue(native.shutdownCalls.isEmpty())
    }

    @Test
    fun shutdownEsNoOpSiYaTermino() {
        val (controller, native) = bootableController()
        controller.prepare()
        controller.requestShutdown(ShutdownReason.USER_EXIT)
        controller.requestShutdown(ShutdownReason.RETRY)
        assertEquals(1, native.shutdownCalls.size)
        val state = controller.state.value as GameSessionState.Terminated
        assertEquals(ShutdownReason.USER_EXIT, state.reason)
    }

    @Test
    fun shutdownDesdeFailedCierraConElMotivoInterno() {
        val (controller, native) = bootableController(
            FakeEngineNative(startResult = Gta4EngineError.INVALID.code),
        )
        val saveDir = tmp.newFolder("save_gta4")
        launchRunning(controller, native, saveDir)
        assertTrue(controller.state.value is GameSessionState.Failed)

        controller.requestShutdown(ShutdownReason.INTERNAL_ERROR)
        val state = controller.state.value as GameSessionState.Terminated
        assertEquals(ShutdownReason.INTERNAL_ERROR, state.reason)
        assertEquals(listOf(4), native.shutdownCalls)
    }
}
