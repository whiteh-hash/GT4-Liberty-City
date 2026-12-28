package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.GameSessionState
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyCharcoal
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyPanelGlass
import com.example.ui.viewmodel.LauncherViewModel
import kotlinx.coroutines.delay
import android.os.Build

/**
 * Diagnóstico real, sin adb y sin permisos: muestra en pantalla lo que el motor
 * (`libgta4iv.so`, tag logcat "gta4", runtime/os/logger.cpp:25) escribió durante
 * la última/actual sesión — la init de GPU (gpu_probe.cpp: "gpu: ... renderer OK
 * / missing ..."), la elección de driver Vulkan ("vk-driver: ...", vk_driver.cpp)
 * y cualquier fallo nativo (DEBUG/libc). Es la evidencia que decide el arreglo de
 * la pantalla negra: qué driver se eligió y qué rechazó el renderizador.
 *
 * Todo lo mostrado es capturado o medido, nada calculado para convencer:
 * - Info del dispositivo: lo que Build reporta (modelo, Android, SOC).
 * - Estado de sesión: la máquina de estados real del controlador.
 * - Auditoría: los eventos que el launcher ya registra.
 * - Log del motor: líneas capturadas por [com.example.data.engine.EngineLogCapture].
 */
@Composable
fun DiagnosticsScreen(
    viewModel: LauncherViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
        as? android.content.ClipboardManager
    val sessionState by viewModel.sessionController.state.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var refreshKey by remember { mutableIntStateOf(0) }
    var copiedLines by remember { mutableStateOf<Int?>(null) }
    BackHandler(onBack = onBack)

    // Refresco de 1 s del snapshot mientras la pantalla está abierta.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            refreshKey++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LibertyObsidian)
            .padding(16.dp),
    ) {
        Text(
            text = "Diagnóstico",
            color = LibertyAmber,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Evidencia real del motor (sin adb). Si el juego se quedó en negro, " +
                "las líneas \"gpu:\" y \"vk-driver:\" dicen qué driver se eligió y qué " +
                "rechazó el renderizador. Usa COPIAR TODO EL LOG y pega aquí la conversación " +
                "— no hace falta guardar nada en el teléfono.",
            color = Color(0xFF9AA3AE),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(LibertyPanelGlass, RoundedCornerShape(10.dp))
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            DiagSection("Dispositivo")
            DiagLines(
                listOf(
                    "Modelo: ${Build.MANUFACTURER} ${Build.MODEL}",
                    "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    "SOC: ${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "— (requiere Android 12+)"}",
                    "ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}",
                ),
            )

            DiagSection("Sesión (estado real del controlador)")
            DiagLines(
                listOf(
                    "Estado: ${sessionStateDescription(sessionState)}",
                    when (val s = sessionState) {
                        is GameSessionState.Active ->
                            "Fase: ${s.phase} · superficie acoplada: ${s.surfaceAttached} · " +
                                "frames: ${s.latestStats?.sampleCount ?: 0} muestras · " +
                                "FPS motor: ${s.latestStats?.fps ?: 0f} · " +
                                "estado motor: ${s.statusText ?: "—"}"
                        is GameSessionState.Failed -> "Fallo (${s.phase}): ${s.reason}"
                        is GameSessionState.Terminated ->
                            "Cierre ${if (s.cleanExit) "limpio" else "parcial"}: ${s.detail ?: s.reason?.label ?: "—"}"
                        else -> "Sin detalles adicionales del estado."
                    },
                ),
            )

            DiagSection("Auditoría del launcher")
            DiagLines(
                uiState.auditLog.take(12).map { e ->
                    "[${e.category}] ${e.message}"
                }.ifEmpty { listOf("(sin eventos aún)") },
            )

            DiagSection("Log del motor (tag gta4) — clave $refreshKey")
            val engineLines = remember(refreshKey) { viewModel.engineLogSnapshot() }
            if (engineLines.isEmpty()) {
                DiagLines(
                    listOf(
                        "(sin líneas aún: se capturan desde que se inicia una sesión de juego; " +
                            "arranca el juego, déjalo unos segundos en pantalla negra y vuelve aquí)",
                    ),
                )
            } else {
                engineLines.takeLast(250).forEach { line ->
                    Text(
                        text = line,
                        color = if (line.contains("vk-driver") || line.contains("gpu:")) LibertyAmber else Color(0xFFB9C2CC),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    // COPIA COMPLETA al portapapeles: sin almacenamiento, sin
                    // compartir. Se copia de la captura completa (no solo las
                    // 250 visibles), tope 3000 líneas más recientes con nota
                    // de recorte si excedió el tope del portapapeles.
                    val all = viewModel.engineLogSnapshot()
                    val body = if (all.size > 3000) {
                        listOf("[recorte: ${all.size - 3000} líneas antiguas fuera del portapapeles]") +
                            all.takeLast(3000)
                    } else {
                        all
                    }
                    val text = (if (body.isEmpty()) {
                        listOf("(captura vacía: arranca el juego y vuelve a Diagnóstico)")
                    } else {
                        body
                    }).joinToString("\n")
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("gta4_log", text))
                    copiedLines = if (body.isEmpty()) 0 else all.size
                },
                colors = ButtonDefaults.buttonColors(containerColor = LibertyAmber, contentColor = LibertyObsidian),
                modifier = Modifier.weight(1f),
            ) {
                Text("Copiar todo el log", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(containerColor = LibertyCharcoal, contentColor = LibertyAmber),
                modifier = Modifier.weight(1f),
            ) {
                Text("Volver")
            }
        }
        copiedLines?.let { n ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (n == 0) "No había líneas todavía: arranca el juego y vuelve."
                else "Copiadas $n líneas al portapapeles — pégalas en la conversación.",
                color = LibertyAmber,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

private fun sessionStateDescription(state: GameSessionState): String = when (state) {
    is GameSessionState.Idle -> "Idle (sin sesión)"
    is GameSessionState.Preparing -> "Preparing (cargando el bridge)"
    is GameSessionState.Ready -> "Ready (motor cargado)"
    is GameSessionState.Blocked -> "Blocked"
    is GameSessionState.Starting -> "Starting"
    is GameSessionState.Active -> "Active"
    is GameSessionState.ShuttingDown -> "ShuttingDown"
    is GameSessionState.Failed -> "Failed"
    is GameSessionState.Terminated -> "Terminated"
}

@Composable
private fun DiagSection(title: String) {
    Spacer(Modifier.height(10.dp))
    Text(
        text = title,
        color = LibertyAmber,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun DiagLines(lines: List<String>) {
    lines.forEach { line ->
        Text(
            text = line,
            color = Color(0xFFB9C2CC),
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(2.dp))
    }
}
