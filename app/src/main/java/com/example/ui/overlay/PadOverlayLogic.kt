package com.example.ui.overlay

import com.example.data.model.ControlGlobalSettings
import com.example.data.model.ControlId
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bits XAMINPUT_GAMEPAD_* del pad virtual del motor. Valores verificados en el
 * código real de LibertyDroid: `android/src/com/gta4port/TouchControls.java:25-28`
 * (el mismo canal que consume `XamInputGetState` vía `os::touch_pad`,
 * `runtime/os/touch_pad.h`). Una prueba fija estos valores literales: cualquier
 * desviación rompería la entrada del juego.
 *
 * Los triggers NO son bits: se envían 0..255 en los campos leftTrigger /
 * rightTrigger de `nativeSetPad` (runtime/os/android_app.cpp:189-203).
 */
object PadBits {
    const val DPAD_UP = 0x0001
    const val DPAD_DOWN = 0x0002
    const val DPAD_LEFT = 0x0004
    const val DPAD_RIGHT = 0x0008
    const val START = 0x0010
    const val BACK = 0x0020
    const val LEFT_THUMB = 0x0040
    const val RIGHT_THUMB = 0x0080
    const val LEFT_SHOULDER = 0x0100
    const val RIGHT_SHOULDER = 0x0200
    const val A = 0x1000
    const val B = 0x2000
    const val X = 0x4000
    const val Y = 0x8000
}

/** Acción real del motor asociada a un control del editor táctil. */
sealed class PadAction {
    /** Bit XAMINPUT_GAMEPAD_* que se OR-an en el campo buttons. */
    data class Button(val bit: Int) : PadAction()

    /** Trigger analógico: pulsado = 255, liberado = 0 (contrato del motor). */
    object TriggerLeft : PadAction() {
        override fun toString(): String = "TriggerLeft"
    }

    object TriggerRight : PadAction() {
        override fun toString(): String = "TriggerRight"
    }

    /** Stick analógico: izquierdo (LX/LY) o derecho (RX/RY), i16 con Y hacia arriba. */
    data class Stick(val left: Boolean) : PadAction()
}

/**
 * Mapeo por defecto ControlId → acción del pad. Es UNA TABLA DE DATOS, no lógica
 * repartida: cambiar un binding toca solo esta tabla (y su prueba).
 *
 * Notas del mapeo (precisión en el juego real PENDIENTE DE VALIDACIÓN en
 * dispositivo, fase E/F; se documenta para que la validación sea reproducible):
 * - FIRE → RT (disparo); JUMP y SPRINT comparten el bit A porque en GTA IV el
 *   sprint sostenido y la acción contextual de trepar usan la misma tecla; el
 *   estado del pad las OR-a y liberar una no suelta la otra.
 * - CROUCH → L3 (LEFT_THUMB), agacharse en el esquema de consola.
 * - VEHICLE → X (entrar/salir de vehículo), WEAPON → Y (selector), RELOAD → RB,
 *   PAUSE → START, AIM_PAD → stick derecho (cámara/mira).
 */
object PadBindings {
    val DEFAULT: Map<ControlId, PadAction> = mapOf(
        ControlId.MOVE_STICK to PadAction.Stick(left = true),
        ControlId.AIM_PAD to PadAction.Stick(left = false),
        ControlId.FIRE to PadAction.TriggerRight,
        ControlId.JUMP to PadAction.Button(PadBits.A),
        ControlId.CROUCH to PadAction.Button(PadBits.LEFT_THUMB),
        ControlId.SPRINT to PadAction.Button(PadBits.A),
        ControlId.RELOAD to PadAction.Button(PadBits.RIGHT_SHOULDER),
        ControlId.VEHICLE to PadAction.Button(PadBits.X),
        ControlId.WEAPON to PadAction.Button(PadBits.Y),
        ControlId.PAUSE to PadAction.Button(PadBits.START),
    )

    fun actionFor(id: ControlId): PadAction =
        requireNotNull(DEFAULT[id]) { "Sin binding de pad para $id; añádalo a PadBindings.DEFAULT" }
}

/**
 * Estado agregado del pad en el contrato EXACTO del motor
 * (`nativeSetPad`: botones u16 XAMINPUT, triggers 0..255, sticks i16 con Y
 * hacia arriba — runtime/os/touch_pad.h). Es lo único que el overlay envía.
 */
data class PadState(
    val buttons: Int = 0,
    val leftTrigger: Int = 0,
    val rightTrigger: Int = 0,
    val thumbLx: Int = 0,
    val thumbLy: Int = 0,
    val thumbRx: Int = 0,
    val thumbRy: Int = 0,
) {
    val isEmpty: Boolean
        get() = this == PadState()
}

/** Instantánea para pintar el overlay sin exponer la mutabilidad interna. */
data class PadOverlaySnapshot(
    val state: PadState,
    val pressed: Set<ControlId>,
)

/**
 * Traduce las interacciones del overlay (pulsar/soltar/mover, con MULTITÁCTIL
 * real: un dedo en el joystick y otro en FIRE a la vez) al estado del pad del
 * motor. Lógica PURA de JVM: sin clases Android, probada sin dispositivo.
 *
 * Contrato de emisión: cada CAMBIO real de estado dispara exactamente una
 * llamada a [onPadChange] (deduplicación: los movimientos del dedo que no
 * mueven el valor i16 no reenvían). [releaseAll] deja el pad en cero y emite
 * una vez: sin botones atascados al ocultar el overlay o perder el gesto.
 *
 * Conexión con el motor (única dirección, sin simulación): el host conecta
 * `onPadChange` a `Gta4Engine.setPad(...)` → `gta4b_set_pad` →
 * `nativeSetPad` → `os::touch_pad::Set`. Con el motor no cargado la fachada
 * ignora la llamada (NOT_LOADED honesto); el canal del overlay sigue emitiendo.
 */
class PadOverlayController(
    private val settings: ControlGlobalSettings,
    private val onPadChange: (PadState) -> Unit,
) {
    private var state = PadState()
    private val pressCounts = HashMap<ControlId, Int>()

    val snapshot: PadOverlaySnapshot
        get() = PadOverlaySnapshot(state, pressCounts.keys.toSet())

    /** Un dedo entra en el control. Dos dedos en el mismo botón: libera con el último. */
    fun press(control: ControlId) {
        val count = pressCounts[control] ?: 0
        pressCounts[control] = count + 1
        if (count == 0) applyAction(control, pressed = true)
    }

    /**
     * Un dedo sale del control. El botón solo se suelta con el último dedo, y
     * su bit solo se limpia cuando ningún OTRO control pulsado lo comparte
     * (JUMP/SPRINT → A): liberar uno no suelta al otro.
     */
    fun release(control: ControlId) {
        val count = pressCounts[control] ?: return
        if (count <= 1) {
            pressCounts.remove(control)
            applyAction(control, pressed = false)
        } else {
            pressCounts[control] = count - 1
        }
    }

    /**
     * Vector del stick en espacio táctil normalizado: x derecha +1, y ABAJO +1
     * (pantalla). La conversión invierte Y al contrato del motor (Y arriba) y
     * aplica zona muerta radial + sensibilidad de [ControlGlobalSettings].
     */
    fun setStick(control: ControlId, normalizedX: Float, normalizedY: Float) {
        val action = PadBindings.actionFor(control)
        if (action !is PadAction.Stick) return
        val (x, y) = stickVector(normalizedX, normalizedY)
        val flippedY = if (settings.invertY && !action.left) -y else y
        update { current ->
            if (action.left) {
                current.copy(thumbLx = x, thumbLy = flippedY)
            } else {
                current.copy(thumbRx = x, thumbRy = flippedY)
            }
        }
    }

    /** El dedo del stick se levantó: el stick vuelve a cero (sin arrastre residual). */
    fun releaseStick(control: ControlId) {
        val action = PadBindings.actionFor(control)
        if (action !is PadAction.Stick) return
        update { current ->
            if (action.left) {
                current.copy(thumbLx = 0, thumbLy = 0)
            } else {
                current.copy(thumbRx = 0, thumbRy = 0)
            }
        }
    }

    /** Ocultar el overlay / fin de gesto / ciclo de vida: TODO a cero, una emisión. */
    fun releaseAll() {
        pressCounts.clear()
        update { PadState() }
    }

    private fun applyAction(control: ControlId, pressed: Boolean) {
        when (val action = PadBindings.actionFor(control)) {
            is PadAction.Button -> update { current ->
                current.copy(
                    buttons = when {
                        pressed -> current.buttons or action.bit
                        // Bit compartido: otro control pulsado lo sostiene, el
                        // estado no cambia y NO se emite (deduplicación estricta;
                        // nativeSetPad es estado absoluto, no necesita tramas
                        // de confirmación).
                        bitHeldByAnotherPressedControl(control, action.bit) -> current.buttons
                        else -> current.buttons and action.bit.inv()
                    },
                )
            }
            PadAction.TriggerLeft -> update { current ->
                current.copy(leftTrigger = if (pressed) TRIGGER_DOWN else 0)
            }
            PadAction.TriggerRight -> update { current ->
                current.copy(rightTrigger = if (pressed) TRIGGER_DOWN else 0)
            }
            is PadAction.Stick -> if (!pressed) releaseStick(control)
            // La pulsación de un stick no cambia el estado: el vector llega vía setStick.
        }
    }

    /**
     * ¿Mantiene OTRO control pulsado este mismo bit? (bits compartidos:
     * JUMP/SPRINT → A en PadBindings.DEFAULT). El bit se limpia solo cuando el
     * último control que lo sostenía se libera: sin soltar botones que siguen
     * pulsados en pantalla.
     */
    private fun bitHeldByAnotherPressedControl(control: ControlId, bit: Int): Boolean =
        pressCounts.any { (id, _) ->
            id != control && (PadBindings.actionFor(id) as? PadAction.Button)?.bit == bit
        }

    private fun update(transform: (PadState) -> PadState) {
        val next = transform(state)
        if (next == state) return // deduplicación: nada cambia, nada se envía
        state = next
        onPadChange(state)
    }

    /**
     * Matemática del stick (puramente funcional para poder probarla):
     * 1. zona muerta radial sobre la magnitud cruda (interior = 0),
     * 2. reescalado del resto a 0..1 conservando la dirección,
     * 3. ganancia de sensibilidad (50 % = 1.0, rango 0.5..1.5),
     * 4. recorte al círculo unitario,
     * 5. conversión a i16 ±32767 con INVERSIÓN de Y (pantalla Y-abajo → motor Y-arriba).
     */
    internal fun stickVector(normalizedX: Float, normalizedY: Float): Pair<Int, Int> {
        val gain = 0.5f + settings.sensitivityPercent / 100f
        val rawMagnitude = sqrt(normalizedX * normalizedX + normalizedY * normalizedY)
        val dead = settings.deadZonePercent / 100f
        if (rawMagnitude <= dead || rawMagnitude == 0f) return 0 to 0
        val factor = ((rawMagnitude - dead) / (1f - dead)).coerceIn(0f, 1f)
        var x = normalizedX / rawMagnitude * factor * gain
        var y = normalizedY / rawMagnitude * factor * gain
        val scaledMagnitude = sqrt(x * x + y * y)
        if (scaledMagnitude > 1f) {
            x /= scaledMagnitude
            y /= scaledMagnitude
        }
        val lx = (x * STICK_MAX).roundToInt()
        val ly = (-y * STICK_MAX).roundToInt() // Y de pantalla abajo +1 → motor arriba negativo
        return lx to ly
    }

    companion object {
        /** Trigger pulsado: 255, techo del contrato del motor (0..255). */
        const val TRIGGER_DOWN = 255

        /** Techo del stick: ±32767 (rango i16 del contrato; el motor aplica clamp otra vez). */
        const val STICK_MAX = 32767
    }
}
