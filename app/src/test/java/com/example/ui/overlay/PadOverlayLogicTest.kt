package com.example.ui.overlay

import com.example.data.model.ControlGlobalSettings
import com.example.data.model.ControlId
import com.example.engine.BRIDGE_ABI_VERSION
import com.example.engine.ENGINE_LIBRARY_DEFAULT
import com.example.engine.EngineNative
import com.example.engine.Gta4Engine
import com.example.engine.Gta4EngineError
import com.example.engine.Gta4bSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * Pruebas del overlay táctil (lógica pura, JVM, sin dispositivo). Cada bloque
 * cita su fuente en el motor:
 * - bits: android/src/com/gta4port/TouchControls.java:25-28;
 * - anchos y clamps: runtime/os/android_app.cpp:189-203 y runtime/os/touch_pad.h;
 * - el canal completo overlay → fachada → EngineNative se prueba con un
 *   sustituto tipado; el salto nativo (gta4b_set_pad → nativeSetPad) ya está
 *   probado en host por bridge/tests, y la entrada en el juego real queda
 *   PENDIENTE DE VALIDACIÓN en dispositivo (fase E/F).
 */
class PadOverlayLogicTest {

    // ---- contrato de bits con el motor ---------------------------------------

    @Test
    fun padBitsMatchTheEngineTouchControlsExactly() {
        // Valores literales de android/src/com/gta4port/TouchControls.java:25-28.
        assertEquals(0x0001, PadBits.DPAD_UP)
        assertEquals(0x0002, PadBits.DPAD_DOWN)
        assertEquals(0x0004, PadBits.DPAD_LEFT)
        assertEquals(0x0008, PadBits.DPAD_RIGHT)
        assertEquals(0x0010, PadBits.START)
        assertEquals(0x0020, PadBits.BACK)
        assertEquals(0x0040, PadBits.LEFT_THUMB)
        assertEquals(0x0080, PadBits.RIGHT_THUMB)
        assertEquals(0x0100, PadBits.LEFT_SHOULDER)
        assertEquals(0x0200, PadBits.RIGHT_SHOULDER)
        assertEquals(0x1000, PadBits.A)
        assertEquals(0x2000, PadBits.B)
        assertEquals(0x4000, PadBits.X)
        assertEquals(0x8000, PadBits.Y)
    }

    @Test
    fun everyEditorControlHasARealPadBinding() {
        for (id in ControlId.entries) {
            // requireNotNull dentro: si falta un binding, esto explota con mensaje.
            PadBindings.actionFor(id)
        }
        assertEquals(10, ControlId.entries.size)
    }

    // ---- botones y triggers ----------------------------------------------------

    @Test
    fun fireSendsTheRightTriggerAtEngineScale() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.FIRE)
        assertEquals(255, emissions.last().rightTrigger)
        assertEquals(0, emissions.last().buttons)

        controller.release(ControlId.FIRE)
        assertEquals(0, emissions.last().rightTrigger)
    }

    @Test
    fun pauseUsesTheStartBitAndCrouchTheLeftThumbBit() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.PAUSE)
        assertEquals(PadBits.START, emissions.last().buttons)
        controller.release(ControlId.PAUSE)

        controller.press(ControlId.CROUCH)
        assertEquals(PadBits.LEFT_THUMB, emissions.last().buttons)
    }

    @Test
    fun sharedBitSurvivesPartialRelease() {
        // JUMP y SPRINT comparten el bit A (decisión documentada en PadBindings):
        // liberar uno NO debe soltar el otro.
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.JUMP)
        assertEquals(PadBits.A, emissions.last().buttons)

        controller.press(ControlId.SPRINT)
        assertEquals(PadBits.A, emissions.last().buttons) // OR: sin cambio → sin emisión extra
        val emissionsAfterBoth = emissions.size

        controller.release(ControlId.JUMP)
        assertEquals(PadBits.A, emissions.last().buttons) // SPRINT sigue manteniendo A (el bit NO se limpia)
        assertEquals(emissionsAfterBoth, emissions.size) // estado idéntico → sin emisión (deduplicación estricta)

        controller.release(ControlId.SPRINT)
        assertEquals(0, emissions.last().buttons)
    }

    // ---- sticks ------------------------------------------------------------------

    @Test
    fun stickDeadZoneProducesZeroInside() {
        val controller = PadOverlayController(ControlGlobalSettings()) { }
        // deadZonePercent=10: una magnitud de 0.05 está dentro de la zona muerta.
        assertEquals(0 to 0, controller.stickVector(0.03f, 0.04f))
    }

    @Test
    fun stickRescalesOutsideTheDeadZone() {
        val controller = PadOverlayController(ControlGlobalSettings()) { }
        // magnitud 0.5, zona muerta 10 %: factor = (0.5-0.1)/0.9 = 4/9.
        val (lx, ly) = controller.stickVector(0.5f, 0f)
        assertEquals(Math.round(32767f * 4f / 9f), lx)
        assertEquals(0, ly)
    }

    @Test
    fun stickYIsFlippedToTheEngineYUpContract() {
        val controller = PadOverlayController(ControlGlobalSettings()) { }
        // Dedo hacia ARRIBA en pantalla (y=-1) → motor Y-arriba POSITIVO.
        assertEquals(0 to PadOverlayController.STICK_MAX, controller.stickVector(0f, -1f))
        // Dedo hacia ABAJO (y=+1) → motor negativo.
        assertEquals(0 to -PadOverlayController.STICK_MAX, controller.stickVector(0f, 1f))
    }

    @Test
    fun sensitivityGainClampsToTheUnitCircle() {
        val settings = ControlGlobalSettings(sensitivityPercent = 100) // ganancia 1.5
        val controller = PadOverlayController(settings) { }
        // (0.8-0.1)/0.9 = 0.7778; x1.5 = 1.1667 → recorte a 1.0.
        val (lx, _) = controller.stickVector(0.8f, 0f)
        assertEquals(PadOverlayController.STICK_MAX, lx)
    }

    @Test
    fun invertYOnlyFlipsTheRightStick() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings(invertY = true)) {
            emissions.add(it)
        }
        controller.setStick(ControlId.AIM_PAD, 0f, -1f)
        assertEquals(-PadOverlayController.STICK_MAX, emissions.last().thumbRy)

        controller.setStick(ControlId.MOVE_STICK, 0f, -1f)
        // El stick izquierdo no se ve afectado por invertY: sigue Y-arriba.
        assertEquals(PadOverlayController.STICK_MAX, emissions.last().thumbLy)
    }

    @Test
    fun leftAndRightSticksAreIndependentChannels() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }
        controller.setStick(ControlId.MOVE_STICK, 1f, 0f)
        assertEquals(PadOverlayController.STICK_MAX, emissions.last().thumbLx)
        assertEquals(0, emissions.last().thumbRx)

        controller.setStick(ControlId.AIM_PAD, -1f, 0f)
        assertEquals(PadOverlayController.STICK_MAX, emissions.last().thumbLx) // intacto
        assertEquals(-PadOverlayController.STICK_MAX, emissions.last().thumbRx)
    }

    // ---- emisión y limpieza ---------------------------------------------------------

    @Test
    fun emissionIsDeduplicatedWhenNothingChanges() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.FIRE) // emisión 1
        controller.setStick(ControlId.MOVE_STICK, 0f, 0f) // (0,0): sin cambio → sin emisión
        controller.setStick(ControlId.MOVE_STICK, 0.5f, 0f) // emisión 2
        controller.setStick(ControlId.MOVE_STICK, 0.5f, 0f) // mismo vector → sin emisión
        assertEquals(2, emissions.size)
    }

    @Test
    fun releaseAllClearsEverythingWithExactlyOneEmission() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.FIRE)
        controller.press(ControlId.JUMP)
        controller.setStick(ControlId.MOVE_STICK, 0.9f, -0.2f)
        val before = emissions.size

        controller.releaseAll()
        assertEquals(before + 1, emissions.size)
        assertEquals(PadState(), emissions.last())
    }

    @Test
    fun twoFingersOnTheSameButtonReleaseWithTheLastOne() {
        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { emissions.add(it) }

        controller.press(ControlId.VEHICLE) // emisión 1 (bit X)
        controller.press(ControlId.VEHICLE) // segundo dedo: sin cambio de estado
        val afterBoth = emissions.size
        controller.release(ControlId.VEHICLE) // el primer dedo se levanta: sigue pulsado
        assertEquals(afterBoth, emissions.size)
        assertEquals(PadBits.X, emissions.last().buttons)
        controller.release(ControlId.VEHICLE) // último dedo: se libera
        assertEquals(0, emissions.last().buttons)
    }

    // ---- canal completo overlay → fachada → EngineNative -----------------------------

    /** Sustituto tipado de EngineNative que graba los estados de pad recibidos. */
    private class RecordingNative : EngineNative {
        val padWrites = mutableListOf<IntArray>()

        override fun abiVersion(): Int = BRIDGE_ABI_VERSION

        override fun handshake(buffer: ByteBuffer): Int {
            buffer.putInt(0, BRIDGE_ABI_VERSION)
            buffer.putInt(4, Gta4bSymbols.REQUIRED_MASK)
            buffer.put(8, 1)
            buffer.position(12)
            buffer.put(ENGINE_LIBRARY_DEFAULT.toByteArray(Charsets.UTF_8).copyOf(40))
            buffer.position(0)
            return Gta4EngineError.OK.code
        }

        override fun start(gameDir: String, saveDir: String, options: Array<String>): Int =
            Gta4EngineError.OK.code

        override fun setOption(key: String, value: String): Int = Gta4EngineError.OK.code

        override fun getFrameStats(buffer: ByteBuffer): Int = Gta4EngineError.NOT_LOADED.code

        override fun setPad(
            buttons: Int,
            leftTrigger: Int,
            rightTrigger: Int,
            thumbLx: Int,
            thumbLy: Int,
            thumbRx: Int,
            thumbRy: Int,
        ) {
            padWrites.add(
                intArrayOf(buttons, leftTrigger, rightTrigger, thumbLx, thumbLy, thumbRx, thumbRy),
            )
        }

        override fun setSurface(surface: Any?) = Unit
        override fun setFocus(focus: Boolean) = Unit
        override fun setBackground(background: Boolean) = Unit
        override fun shutdown(reason: Int): Int = Gta4EngineError.ENGINE.code
        override fun status(): String? = null
        override fun lastError(): String? = null
    }

    @Test
    fun overlayDrivesTheRealFacadeChainToEngineNative() {
        val native = RecordingNative()
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = { })
        assertTrue(engine.load().isSuccess)

        val emissions = mutableListOf<PadState>()
        val controller = PadOverlayController(ControlGlobalSettings()) { state ->
            engine.setPad(
                buttons = state.buttons,
                leftTrigger = state.leftTrigger,
                rightTrigger = state.rightTrigger,
                thumbLx = state.thumbLx,
                thumbLy = state.thumbLy,
                thumbRx = state.thumbRx,
                thumbRy = state.thumbRy,
            )
        }

        controller.press(ControlId.FIRE)
        controller.setStick(ControlId.MOVE_STICK, 0f, -1f)
        controller.releaseAll()

        assertEquals(3, native.padWrites.size)
        // FIRE: rightTrigger = 255, todo lo demás en cero.
        assertTrue(native.padWrites[0].contentEquals(intArrayOf(0, 0, 255, 0, 0, 0, 0)))
        // Stick arriba: thumbLy = +32767 (Y-arriba del motor), el trigger sigue pulsado.
        assertTrue(native.padWrites[1].contentEquals(intArrayOf(0, 0, 255, 0, 32767, 0, 0)))
        // releaseAll: pad completo a cero.
        assertTrue(native.padWrites[2].contentEquals(intArrayOf(0, 0, 0, 0, 0, 0, 0)))
    }

    @Test
    fun overlayWithEngineNotLoadedEmitsButTheFacadeDoesNotSimulate() {
        val native = RecordingNative()
        val engine = Gta4Engine(native, apiLevel = 34, loadLibrary = { })
        // SIN load(): la fachada debe ignorar el pad (NOT_LOADED honesto, no simulación).

        var emissions = 0
        val controller = PadOverlayController(ControlGlobalSettings()) { _ ->
            emissions++
            engine.setPad(0, 0, 0, 0, 0, 0, 0)
        }
        controller.press(ControlId.JUMP)
        controller.releaseAll()

        assertEquals(2, emissions) // el canal del overlay emite de verdad
        assertEquals(0, native.padWrites.size) // pero nada llega al motor sin librería
    }
}
