package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.engine.DeviceInfo
import com.example.engine.FrameStats
import com.example.data.model.TelemetrySnapshot
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.FrametimeChart
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyGreen
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyOrange
import com.example.ui.theme.LibertyPanelElevated
import com.example.ui.theme.LibertyRed
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary
import com.example.ui.theme.OswaldFamily

@Composable
fun PerformanceScreen(
    telemetry: TelemetrySnapshot,
    deviceInfo: DeviceInfo?,
    cacheBytesText: String,
    diagnosticJson: String?,
    engineStats: FrameStats?,
    engineStatusText: String?,
    onGenerateDiagnostic: () -> Unit,
    onDismissDiagnostic: () -> Unit,
    onCopyDiagnostic: () -> Unit,
    onClearCache: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    LibertyBackdrop(
        drawableRes = R.drawable.img_harbor_night,
        contentDescription = stringResource(R.string.cd_harbor_night),
        scrimAlphaLeft = 0.85f,
        scrimAlphaRight = 0.45f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Rendimiento",
                subtitle = null,
                onBack = onBack,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlassPanel(
                    modifier = Modifier
                        .weight(0.38f)
                        .fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column {
                                Text("FPS del Launcher", style = MaterialTheme.typography.labelSmall, color = LibertyTextSecondary)
                                Text(
                                    text = telemetry.fpsText,
                                    fontFamily = OswaldFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 40.sp,
                                    color = when {
                                        telemetry.currentFps >= 55f -> LibertyAmber
                                        telemetry.currentFps >= 45f -> LibertyGreen
                                        telemetry.currentFps > 0f -> LibertyRed
                                        else -> LibertyTextMuted
                                    },
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("p50 ${"%.1f".format(telemetry.p50Ms)} ms", style = MaterialTheme.typography.labelSmall, color = LibertyTextSecondary)
                                Text("p95 ${"%.1f".format(telemetry.p95Ms)} ms", style = MaterialTheme.typography.labelSmall, color = LibertyAmber)
                            }
                        }

                        MetricRow("CPU del Launcher", telemetry.cpu.valueText, telemetry.cpu.available)
                        MetricRow("Uso de GPU", telemetry.gpu.valueText, telemetry.gpu.available)
                        MetricRow("Memoria (RAM)", telemetry.ram.valueText, telemetry.ram.available)
                        MetricRow("Caché App", cacheBytesText, true)

                        // Telemetría REAL del motor vía el bridge (R11): ventana de
                        // 240 muestras del frame counter nativo, sondeada a 500 ms.
                        // Sin sesión activa se muestra honestamente como sin datos.
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column {
                                Text("FPS del Juego (motor)", style = MaterialTheme.typography.labelSmall, color = LibertyTextSecondary)
                                Text(
                                    text = engineStats?.fps?.let { "%.0f".format(it) } ?: "—",
                                    fontFamily = OswaldFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 40.sp,
                                    color = when {
                                        engineStats == null -> LibertyTextMuted
                                        engineStats.fps >= 55f -> LibertyAmber
                                        engineStats.fps >= 45f -> LibertyGreen
                                        engineStats.fps > 0f -> LibertyRed
                                        else -> LibertyTextMuted
                                    },
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "p50 ${"%.1f".format(engineStats?.p50Ms ?: 0f)} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LibertyTextSecondary,
                                )
                                Text(
                                    "p99 ${"%.1f".format(engineStats?.p99Ms ?: 0f)} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LibertyAmber,
                                )
                            }
                        }
                        MetricRow(
                            "Ventana del motor",
                            engineStats?.let { "${it.sampleCount} muestras · peor %.1f ms".format(it.worstMs) } ?: "sin motor activo",
                            engineStats != null,
                        )
                        if (engineStatusText != null) {
                            Text(
                                text = engineStatusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyTextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FrametimeChart(
                        samples = telemetry.samples,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                    GlassPanel(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Temperatura del Dispositivo (Batería)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LibertyTextSecondary,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = telemetry.thermalStatus.valueText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LibertyTextMuted,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = telemetry.batteryTemp.valueText,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = LibertyAmber,
                                )
                            }
                        }
                    }
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.SQUARE, stringResource(R.string.legend_diagnostic), testTag = "perf_diagnostic_button", onClick = onGenerateDiagnostic),
                    LegendAction(LegendKey.TRIANGLE, stringResource(R.string.legend_clear_cache), testTag = "perf_clear_cache_button", onClick = onClearCache),
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_back), testTag = "perf_back_button", onClick = onBack),
                ),
            )
        }

        if (diagnosticJson != null) {
            AlertDialog(
                onDismissRequest = onDismissDiagnostic,
                containerColor = LibertyPanelElevated,
                title = { Text("DIAGNÓSTICO DEL DISPOSITIVO", style = MaterialTheme.typography.titleLarge, color = LibertyAmber) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .background(LibertyObsidian, RoundedCornerShape(4.dp))
                            .border(1.dp, LibertyBorderSubtle, RoundedCornerShape(4.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        Text(diagnosticJson, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = LibertyTextPrimary)
                    }
                },
                confirmButton = {
                    Button(
                        onClick = onCopyDiagnostic,
                        colors = ButtonDefaults.buttonColors(containerColor = LibertyAmber, contentColor = LibertyTextOnAmber),
                        modifier = Modifier.heightIn(min = 44.dp).testTag("diag_copy_button"),
                    ) { Text("Copiar") }
                },
                dismissButton = {
                    OutlinedButton(onClick = onDismissDiagnostic, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("Cerrar", color = LibertyTextSecondary)
                    }
                },
            )
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, available: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(LibertyObsidian.copy(alpha = 0.50f), RoundedCornerShape(3.dp))
            .border(0.5.dp, LibertyBorderSubtle, RoundedCornerShape(3.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = LibertyTextSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = if (available) LibertyTextPrimary else LibertyOrange,
        )
    }
}
