package com.example.engine

import com.example.data.model.AuditEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * Pruebas de contrato de la FACHADA Kotlin contra un sustituto de EngineNative.
 *
 * Estas pruebas cubren la lógica de carga, verificación de ABI, códigos de error
 * y telemetría del lado Kotlin. NO sustituyen (a) la prueba del bridge nativo en
 * host (bridge/tests/run_host_tests.sh, contra librería de prueba) ni (b) la
 * validación en dispositivo con el motor real, que queda PENDIENTE DE VALIDACIÓN.
 */
class BridgeContractTest {

    /** Sustituto tipado de EngineNative: graba llamadas y permite configurar el handshake. */
    private class FakeEngineNative(
        var abi: Int = BRIDGE_ABI_VERSION,
        var symbolsMask: Int = Gta4bSymbols.REQUIRED_MASK,
        var gameLibLoaded: Boolean = false,
        var handshakeResult: Int = Gta4EngineError.OK.code,
        var startResult: Int = Gta4EngineError.OK.code,
        var setOptionResult: Int = Gta4EngineError.OK.code,
        var shutdownResult: Int = Gta4EngineError.ENGINE.code,
        var stats: FrameStats? = null,
    ) : EngineNative {
        var libraryLoads = mutableListOf<String>()
        var starts = mutableListOf<Pair<String, List<String>>>()
        var optionWrites = mutableListOf<Pair<String, String>>()
        var padWrites = mutableListOf<IntArray>()
        var surfaces = mutableListOf<Any?>()
        var focusValues = mutableListOf<Boolean>()
        var backgroundValues = mutableListOf<Boolean>()
        var statPolls = 0

        override fun abiVersion(): Int = abi

        override fun handshake(buffer: ByteBuffer): Int {
            buffer.putInt(0, abi)
            buffer.putInt(4, symbolsMask)
            buffer.put(8, if (gameLibLoaded) 1 else 0)
            val name = if (gameLibLoaded) ENGINE_LIBRARY_DEFAULT else ""
            val bytes = name.toByteArray(Charsets.UTF_8).copyOf(40)
            buffer.position(12)
            buffer.put(bytes)
            buffer.position(0)
            return handshakeResult
        }

        override fun start(gameDir: String, saveDir: String, options: Array<String>): Int {
            starts.add(gameDir to options.toList())
            return startResult
        }

        override fun setOption(key: String, value: String): Int {
            optionWrites.add(key to value)
            return setOptionResult
        }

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
        ) {
            padWrites.add(intArrayOf(buttons, leftTrigger, rightTrigger, thumbLx, thumbLy, thumbRx, thumbRy))
        }

        override fun setSurface(surface: Any?) {
            surfaces.add(surface)
        }

        override fun setFocus(focus: Boolean) {
            focusValues.add(focus)
        }

        override fun setBackground(background: Boolean) {
            backgroundValues.add(background)
        }

        override fun shutdown(reason: Int): Int = shutdownResult

        override fun status(): String? = "kernel montado"
        override fun lastError(): String? = "sin errores"
    }

    private class RecordingLoader : (String) -> Unit {
        val loaded = mutableListOf<String>()
        override fun invoke(name: String) {
            loaded.add(name)
        }
    }

    @Test
    fun loadRefusesDevicesBelowTheRealApiFloor() {
        val loader = RecordingLoader()
        val engine = Gta4Engine(FakeEngineNative(), apiLevel = 24, loadLibrary = loader)
        val result = engine.load()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("API 26"))
        assertTrue(loader.loaded.isEmpty()) // ni siquiera intenta cargar la .so
        assertFalse(engine.loaded)
    }

    @Test
    fun loadVerifiesAbiAndSymbolsAndReportsEngineLibrary() {
        val loader = RecordingLoader()
        val native = FakeEngineNative(gameLibLoaded = true)
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = loader)
        val result = engine.load()
        assertTrue(result.isSuccess)
        assertTrue(loader.loaded.contains("gta4bridge"))
        assertEquals(ENGINE_LIBRARY_DEFAULT, result.getOrNull()!!.gameLibName)
        assertTrue(engine.loaded)
    }

    @Test
    fun loadFailsOnAbiMismatchWithExplicitReason() {
        val engine = Gta4Engine(FakeEngineNative(abi = 2), apiLevel = 34, loadLibrary = RecordingLoader())
        val result = engine.load()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("v2"))
        assertFalse(engine.loaded)
    }

    @Test
    fun loadFailsWhenEngineSymbolsAreMissing() {
        val native = FakeEngineNative(symbolsMask = Gta4bSymbols.REQUIRED_MASK and (1 shl 4).inv())
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = RecordingLoader())
        val result = engine.load()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("nativeSetPad"))
        assertEquals(listOf("nativeSetPad"), Gta4bSymbols.missing(Gta4bSymbols.REQUIRED_MASK and (1 shl 4).inv()))
    }

    @Test
    fun startAndSetOptionPropagateTypedErrorsAndAudit() {
        val native = FakeEngineNative(gameLibLoaded = true)
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = RecordingLoader())
        engine.load()

        val events = mutableListOf<AuditEvent>()
        engine.auditSink = { event -> events.add(event) }

        assertEquals(
            Gta4EngineError.OK,
            engine.start("/game", "/save_gta4", listOf("GTA4_TOUCH=0")),
        )
        assertEquals(1, native.starts.size)
        assertEquals("/game" to listOf("GTA4_TOUCH=0"), native.starts.first())

        native.startResult = Gta4EngineError.INVALID.code
        assertEquals(Gta4EngineError.INVALID, engine.start("", "", emptyList()))
        assertTrue(events.last().isError) // el fallo quedó auditado

        assertEquals(Gta4EngineError.OK, engine.setOption("frame_limit", "60"))
        assertEquals("frame_limit" to "60", native.optionWrites.first())
    }

    @Test
    fun startWithoutLoadIsRejectedAsNotLoaded() {
        val engine = Gta4Engine(FakeEngineNative(), apiLevel = 34, loadLibrary = RecordingLoader())
        assertEquals(Gta4EngineError.NOT_LOADED, engine.start("/game", "/save", emptyList()))
        assertEquals(Gta4EngineError.NOT_LOADED, engine.setOption("quality", "alta"))
        assertNull(engine.pollFrameStats())
    }

    @Test
    fun frameStatsRoundTripThroughDirectBuffer() {
        val native = FakeEngineNative(
            gameLibLoaded = true,
            stats = FrameStats(
                sampleCount = 42,
                timestampMs = 1_700_000_000_000,
                fps = 58.5f,
                longestMs = 19.2f,
                avgMs = 17.1f,
                p50Ms = 16.7f,
                p95Ms = 22.4f,
                p99Ms = 28.9f,
                worstMs = 33.3f,
            ),
        )
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = RecordingLoader())
        engine.load()
        val stats = engine.pollFrameStats()!!
        assertEquals(42, stats.sampleCount)
        assertEquals(1_700_000_000_000, stats.timestampMs)
        assertEquals(58.5f, stats.fps)
        assertEquals(19.2f, stats.longestMs)
        assertEquals(33.3f, stats.worstMs)
        assertEquals(1, native.statPolls)
    }

    @Test
    fun padSurfaceFocusBackgroundForwardWithoutSimulation() {
        val native = FakeEngineNative(gameLibLoaded = true)
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = RecordingLoader())
        engine.load()

        engine.setPad(buttons = 0xFFFF, leftTrigger = 255, rightTrigger = 0, thumbLx = -32768, thumbLy = 32767, thumbRx = 0, thumbRy = 0)
        assertEquals(1, native.padWrites.size)
        assertEquals(0xFFFF, native.padWrites[0][0])
        assertEquals(-32768, native.padWrites[0][3])

        val marker = Any()
        engine.setSurface(marker)
        assertEquals(marker, native.surfaces.first())
        engine.setSurface(null)
        assertEquals(null, native.surfaces[1])

        engine.setFocus(false)
        engine.setBackground(true)
        assertEquals(listOf(false), native.focusValues)
        assertEquals(listOf(true), native.backgroundValues)
    }

    @Test
    fun shutdownNeverFakesSuccessWhileTheFullSequenceIsPending() {
        val native = FakeEngineNative(gameLibLoaded = true, shutdownResult = Gta4EngineError.ENGINE.code)
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = RecordingLoader())
        engine.load()
        assertEquals(Gta4EngineError.ENGINE, engine.shutdown(reason = 3))
        // La secuencia completa es C-4: el resultado no puede ser OK hasta entonces.
    }

    @Test
    fun abiCheckReportsMissingSymbolsByRealName() {
        val verdict = AbiCheck.validate(
            // 0b1101111: sin el bit 4 (índice 4 de la lista = nativeSetPad).
            HandshakeInfo(BRIDGE_ABI_VERSION, symbolsFoundMask = 0b1101111, gameLibLoaded = true, gameLibName = "libgta4iv.so"),
        )
        assertFalse(verdict.ok)
        assertTrue(verdict.failureReason!!.contains("nativeSetPad"))

        val ok = AbiCheck.validate(
            HandshakeInfo(BRIDGE_ABI_VERSION, Gta4bSymbols.REQUIRED_MASK, true, "libgta4iv.so"),
        )
        assertTrue(ok.ok)
    }
}
