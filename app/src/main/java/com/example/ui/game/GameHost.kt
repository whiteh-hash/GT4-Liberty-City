package com.example.ui.game

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.ActivePhase
import com.example.engine.GameSessionController
import com.example.engine.GameSessionState
import com.example.engine.ShutdownReason
import com.example.data.model.ControlGlobalSettings
import com.example.data.model.TouchPreset
import com.example.ui.components.LibertyDialog
import com.example.ui.components.StatusPill
import com.example.ui.overlay.GamepadOverlay
import com.example.ui.overlay.PadState
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyObsidian
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Pantalla anfitriona del juego (etapa C-2). Aloja el SurfaceView cuya
 * superficie se entrega al motor vía el bridge, y traduce el ciclo de vida
 * Android a la máquina de estados de [GameSessionController]:
 *
 * - surfaceCreated / surfaceDestroyed → attachSurface / detachSurface.
 * - ON_RESUME / ON_PAUSE → foco y congelación por segundo plano (el motor
 *   pulsa START 200 ms al perder foco; android_app.cpp:212-223).
 * - Sondeo de 500 ms → telemetría real del bridge y detección honesta de
 *   parada (120 s sin frames con superficie acoplada).
 * - Back → cierre por [ShutdownReason.USER_EXIT]; la salida al menú ocurre
 *   cuando la sesión termina (sin abandonar el motor a mitad de cierre).
 *
 * Esta pantalla no cambia el diseño del launcher: es una pantalla nueva que
 * solo existe cuando la sesión de juego lo exige. El arranque real en
 * dispositivo queda PENDIENTE DE VALIDACIÓN (etapa C-5, sin .so del motor).
 */
@Composable
fun GameHostScreen(
    controller: GameSessionController,
    preset: TouchPreset,
    controlSettings: ControlGlobalSettings,
    onPadChange: (PadState) -> Unit,
    onExit: () -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    BackHandler(enabled = state !is GameSessionState.Terminated) {
        controller.requestShutdown(ShutdownReason.USER_EXIT)
    }

    // Carga del bridge + verificación de ABI al entrar (no-op si ya está listo).
    LaunchedEffect(Unit) {
        controller.prepare()
    }

    // Sondeo de telemetría real mientras la sesión está activa. La clave es la
    // fase (estable durante RUNNING) para no reiniciar el bucle en cada muestra.
    val activePhase = (state as? GameSessionState.Active)?.phase
    LaunchedEffect(activePhase) {
        if (activePhase != null) {
            while (isActive) {
                controller.poll()
                delay(GameSessionController.POLL_INTERVAL_MS)
            }
        }
    }

    // Salida al menú solo cuando la sesión terminó de cerrarse.
    LaunchedEffect(state is GameSessionState.Terminated) {
        if (state is GameSessionState.Terminated) {
            delay(250)
            onExit()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    controller.onBackground(false)
                    controller.onFocus(true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    controller.onFocus(false)
                    controller.onBackground(true)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.detachSurface()
            controller.requestShutdown(ShutdownReason.USER_EXIT)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LibertyObsidian),
    ) {
        AndroidView(
            factory = { context ->
                android.view.SurfaceView(context).apply {
                    holder.addCallback(
                        object : android.view.SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                                controller.attachSurface(holder.surface)
                            }

                            override fun surfaceChanged(
                                holder: android.view.SurfaceHolder,
                                format: Int,
                                width: Int,
                                height: Int,
                            ) {
                                // El motor gestiona el tamaño de su swapchain; sin canal
                                // de resize en ABI v1, nada que reenviar.
                            }

                            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                                controller.detachSurface()
                            }
                        },
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Overlay táctil del launcher: ÚNICO escritor de os::touch_pad en esta
        // integración (C-1); activo solo con la sesión viva. Sus coordenadas
        // son las del preset activo del editor, persistidas y versionadas.
        if (state is GameSessionState.Active) {
            GamepadOverlay(
                preset = preset,
                settings = controlSettings,
                onPadChange = onPadChange,
                modifier = Modifier.fillMaxSize(),
            )
        }

        when (val s = state) {
            is GameSessionState.Preparing -> SessionPill("Cargando el bridge del motor…")
            is GameSessionState.Starting -> SessionPill("Arrancando el motor…")
            is GameSessionState.ShuttingDown ->
                SessionPill("Cerrando el motor (${s.reason.label})…")
            is GameSessionState.Active -> {
                when (s.phase) {
                    ActivePhase.PAUSED -> SessionPill("PAUSA — el motor perdió el foco")
                    ActivePhase.BACKGROUNDED -> SessionPill("Congelado en segundo plano")
                    ActivePhase.RUNNING -> Unit
                }
            }
            is GameSessionState.Ready,
            is GameSessionState.Idle,
            -> Unit
            is GameSessionState.Blocked -> LibertyDialog(
                title = "Motor no disponible",
                body = s.reason,
                confirmText = "Volver al menú",
                dismissText = "Volver al menú",
                onConfirm = onExit,
                onDismiss = onExit,
            )
            is GameSessionState.Failed -> LibertyDialog(
                title = "Sesión detenida",
                body = s.reason,
                confirmText = "Cerrar y volver",
                dismissText = "Cerrar y volver",
                onConfirm = { controller.requestShutdown(ShutdownReason.INTERNAL_ERROR) },
                onDismiss = { controller.requestShutdown(ShutdownReason.INTERNAL_ERROR) },
            )
            is GameSessionState.Terminated -> SessionPill(
                if (s.cleanExit) "Sesión cerrada" else "Sesión cerrada (cierre parcial; secuencia completa en C-4)",
            )
        }
    }
}

@Composable
private fun SessionPill(text: String) {
    // Contenedor propio: la extensión Modifier.align solo existe dentro de
    // BoxScope, y esta píldora se llama desde el `when` del anfitrión. Un Box
    // sin modificadores de entrada NO consume toques: llegan al juego/overlay.
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        StatusPill(
            text = text,
            color = LibertyAmber,
            modifier = Modifier.padding(top = 18.dp),
        )
    }
}
