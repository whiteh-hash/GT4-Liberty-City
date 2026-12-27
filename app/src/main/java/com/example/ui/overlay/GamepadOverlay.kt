package com.example.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ControlGlobalSettings
import com.example.data.model.ControlId
import com.example.data.model.ControlShape
import com.example.data.model.TouchControlItem
import com.example.data.model.TouchPreset
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Overlay táctil del launcher: pinta los controles del PRESET ACTIVO del editor
 * (mismas posiciones normalizadas del safe-zone, `touch_presets.json`, schema v1)
 * y convierte los gestos MULTITÁCTILES reales en el estado del pad del motor.
 *
 * Único canal de salida: [onPadChange] con [PadState]; el host lo conecta a
 * `Gta4Engine.setPad` → `gta4b_set_pad` → `nativeSetPad`. No hay simulación ni
 * segunda vía de entrada: el pad táctil del motor (TouchControls.java del APK
 * del motor) NO viaja en este APK, así que este overlay es el único escritor
 * de `os::touch_pad` (verificado en IMPLEMENTATION_REPORT.md, C-1).
 *
 * Comportamiento multitáctil (replica el pad del motor, TouchControls.java):
 * - cada dedo se asigna al control que tocó al BAJAR y se mantiene hasta levantarlo;
 * - joystick flotante: el origen es donde aterriza el dedo;
 * - al terminar/cancelar el gesto o salir de composición, TODO se libera
 *   ([PadOverlayController.releaseAll]): sin botones atascados.
 */
@Composable
fun GamepadOverlay(
    preset: TouchPreset,
    settings: ControlGlobalSettings,
    onPadChange: (PadState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val controller = remember(settings) { PadOverlayController(settings, onPadChange) }
    DisposableEffect(controller) {
        onDispose { controller.releaseAll() }
    }
    if (!settings.showControls) {
        // El usuario apagó la visibilidad: sin captura de dedos y pad en cero.
        Box(modifier.fillMaxSize())
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val controls = remember(preset, widthPx, heightPx) {
            preset.adaptToViewport(widthPx, heightPx).filter { it.visible }
        }
        val hitboxes = remember(controls, density) {
            controls.associate { it.id to buildHitbox(it, widthPx, heightPx, density) }
        }
        var snapshot by remember(controller) { mutableStateOf(controller.snapshot) }
        val afterInteraction = { snapshot = controller.snapshot }

        fun hitTest(position: Offset): ControlId? {
            var best: ControlId? = null
            var bestScore = Float.MAX_VALUE
            for ((id, box) in hitboxes) {
                val dx = position.x - box.center.x
                val dy = position.y - box.center.y
                val distance = sqrt(dx * dx + dy * dy)
                // 1.25: tolerancia de dedo sobre el dibujo (los dedos no son punteros).
                if (distance <= box.radiusPx * 1.25f) {
                    val score = distance / box.radiusPx
                    if (score < bestScore) {
                        best = id
                        bestScore = score
                    }
                }
            }
            return best
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(controls, settings) {
                    awaitEachGesture {
                        val assigned = HashMap<PointerId, ControlId>()
                        val stickOrigins = HashMap<PointerId, Offset>()
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                for (change in event.changes) {
                                    val pointer = change.id
                                    when {
                                        change.isPressed && !assigned.containsKey(pointer) -> {
                                            val hit = hitTest(change.position)
                                            if (hit != null) {
                                                assigned[pointer] = hit
                                                if (hit.shape == ControlShape.JOYSTICK) {
                                                    stickOrigins[pointer] = change.position
                                                }
                                                controller.press(hit)
                                                afterInteraction()
                                            }
                                        }
                                        !change.isPressed && assigned.containsKey(pointer) -> {
                                            val control = assigned.remove(pointer)
                                            stickOrigins.remove(pointer)
                                            if (control != null) {
                                                if (control.shape == ControlShape.JOYSTICK) {
                                                    controller.releaseStick(control)
                                                } else {
                                                    controller.release(control)
                                                }
                                                afterInteraction()
                                            }
                                        }
                                        change.isPressed && assigned.containsKey(pointer) -> {
                                            val origin = stickOrigins[pointer]
                                            if (origin != null) {
                                                val control = assigned.getValue(pointer)
                                                val radius = hitboxes.getValue(control).radiusPx
                                                val normalizedX = (change.position.x - origin.x) / radius
                                                val normalizedY = (change.position.y - origin.y) / radius
                                                controller.setStick(control, normalizedX, normalizedY)
                                                afterInteraction()
                                            }
                                        }
                                    }
                                }
                                if (event.changes.all { !it.isPressed }) break
                            }
                        } finally {
                            // Gesto cancelado (multiventana, rotación): nada queda pulsado.
                            for (control in assigned.values.distinct()) {
                                if (control.shape == ControlShape.JOYSTICK) {
                                    controller.releaseStick(control)
                                } else {
                                    controller.release(control)
                                }
                            }
                            afterInteraction()
                        }
                    }
                },
        )

        for (item in controls) {
            val box = hitboxes.getValue(item.id)
            val knob = if (item.id == ControlId.MOVE_STICK) {
                val x = snapshot.state.thumbLx / PadOverlayController.STICK_MAX.toFloat()
                val y = -snapshot.state.thumbLy / PadOverlayController.STICK_MAX.toFloat()
                Offset(x * box.radiusPx, y * box.radiusPx)
            } else if (item.id == ControlId.AIM_PAD) {
                val x = snapshot.state.thumbRx / PadOverlayController.STICK_MAX.toFloat()
                val y = -snapshot.state.thumbRy / PadOverlayController.STICK_MAX.toFloat()
                Offset(x * box.radiusPx, y * box.radiusPx)
            } else {
                Offset.Zero
            }
            DrawnControl(
                item = item,
                center = box.center,
                radiusPx = box.radiusPx,
                pressed = item.id in snapshot.pressed,
                knobOffsetPx = knob,
            )
        }
    }
}

/** Geometría de impacto en píxeles de pantalla, desde el control normalizado. */
private data class OverlayHitbox(val center: Offset, val radiusPx: Float)

private fun buildHitbox(
    item: TouchControlItem,
    widthPx: Float,
    heightPx: Float,
    density: Density,
): OverlayHitbox {
    val baseRadiusDp = when (item.id.shape) {
        ControlShape.JOYSTICK -> 52f
        ControlShape.CIRCLE -> 30f
        ControlShape.PILL -> 32f
    }
    return with(density) {
        OverlayHitbox(
            center = Offset(item.x * widthPx, item.y * heightPx),
            radiusPx = baseRadiusDp.dp.toPx() * item.scale,
        )
    }
}

@Composable
private fun DrawnControl(
    item: TouchControlItem,
    center: Offset,
    radiusPx: Float,
    pressed: Boolean,
    knobOffsetPx: Offset,
) {
    val density = LocalDensity.current
    val idleFill = Color(0xB30A0D12)
    val idleBorder = Color(0x88FFFFFF)
    val fill = if (pressed) {
        MaterialTheme.colorScheme.primary.copy(alpha = item.opacity)
    } else {
        idleFill.copy(alpha = item.opacity)
    }
    val border = if (pressed) MaterialTheme.colorScheme.primary else idleBorder
    val label = item.id.shortCode
    val pxToDp = { px: Float -> (px / density.density).dp }
    when (item.id.shape) {
        ControlShape.JOYSTICK -> {
            val diameter = pxToDp(radiusPx * 2f)
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (center.x - radiusPx).roundToInt(),
                            (center.y - radiusPx).roundToInt(),
                        )
                    }
                    .size(diameter)
                    .clip(CircleShape)
                    .background(fill)
                    .border(2.dp, border, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .offset {
                            IntOffset(knobOffsetPx.x.roundToInt(), knobOffsetPx.y.roundToInt())
                        }
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (pressed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color(0x66FFFFFF)
                            },
                        ),
                )
            }
        }
        ControlShape.CIRCLE -> {
            val diameter = pxToDp(radiusPx * 2f)
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (center.x - radiusPx).roundToInt(),
                            (center.y - radiusPx).roundToInt(),
                        )
                    }
                    .size(diameter)
                    .clip(CircleShape)
                    .background(fill)
                    .border(2.dp, border, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
            }
        }
        ControlShape.PILL -> {
            val width = pxToDp(radiusPx * 2.1f)
            val height = pxToDp(radiusPx * 1.1f)
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (center.x - radiusPx * 1.05f).roundToInt(),
                            (center.y - radiusPx * 0.55f).roundToInt(),
                        )
                    }
                    .size(width, height)
                    .clip(RoundedCornerShape(50))
                    .background(fill)
                    .border(2.dp, border, RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
            }
        }
    }
}
