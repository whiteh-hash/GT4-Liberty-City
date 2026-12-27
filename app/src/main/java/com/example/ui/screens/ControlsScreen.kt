package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.ControlGlobalSettings
import com.example.data.model.TouchPreset
import com.example.data.model.TouchPresetStoreState
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.SettingOptionRow
import com.example.ui.components.StatusPill
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyGreen
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyOrange
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary

/**
 * ControlsScreen faithful to Referencia B:
 * clean left single-line settings + translucent console controller diagram with pointer
 * callouts on the right + button to open the full interactive touch editor.
 */
@Composable
fun ControlsScreen(
    presetStore: TouchPresetStoreState,
    draftSettings: ControlGlobalSettings,
    dirty: Boolean,
    onUpdateDraft: ((ControlGlobalSettings) -> ControlGlobalSettings) -> Unit,
    onSelectPreset: (String) -> Unit,
    onOpenEditor: () -> Unit,
    onApply: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var focusedIndex by remember { mutableIntStateOf(0) }
    val presets = presetStore.presets
    val activeIdx = presets.indexOfFirst { it.id == draftSettings.activePresetId }.coerceAtLeast(0)
    val activePreset: TouchPreset = presets[activeIdx]

    LibertyBackdrop(
        drawableRes = R.drawable.img_harbor_night,
        contentDescription = stringResource(R.string.cd_harbor_night),
        scrimAlphaLeft = 0.85f,
        scrimAlphaRight = 0.35f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Controles",
                subtitle = "${activePreset.name} · ${presets.size} preset(s)",
                onBack = onBack,
                trailing = {
                    StatusPill(
                        text = if (dirty) "Sin guardar" else "Guardado",
                        color = if (dirty) LibertyAmber else LibertyGreen,
                    )
                },
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlassPanel(
                    modifier = Modifier
                        .weight(0.50f)
                        .fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (presetStore.corruptionWarning != null) {
                            Text(
                                text = "⚠ ${presetStore.corruptionWarning}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyOrange,
                                modifier = Modifier.padding(4.dp),
                            )
                        }
                        SettingOptionRow(
                            label = "Disposición de Controles",
                            valueText = activePreset.name,
                            selected = focusedIndex == 0,
                            onSelect = { focusedIndex = 0 },
                            onPrev = {
                                val next = presets[(activeIdx - 1 + presets.size) % presets.size]
                                onUpdateDraft { it.copy(activePresetId = next.id) }
                                onSelectPreset(next.id)
                            },
                            onNext = {
                                val next = presets[(activeIdx + 1) % presets.size]
                                onUpdateDraft { it.copy(activePresetId = next.id) }
                                onSelectPreset(next.id)
                            },
                            testTagPrefix = "controls_preset",
                        )
                        SettingOptionRow(
                            label = "Sensibilidad",
                            valueText = "${draftSettings.sensitivityPercent}%",
                            selected = focusedIndex == 1,
                            onSelect = { focusedIndex = 1 },
                            onPrev = { onUpdateDraft { it.copy(sensitivityPercent = (it.sensitivityPercent - 5).coerceAtLeast(10)) } },
                            onNext = { onUpdateDraft { it.copy(sensitivityPercent = (it.sensitivityPercent + 5).coerceAtMost(200)) } },
                            testTagPrefix = "controls_sensitivity",
                        )
                        SettingOptionRow(
                            label = "Invertir Eje Y",
                            valueText = if (draftSettings.invertY) "Activado" else "Desactivado",
                            selected = focusedIndex == 2,
                            onSelect = { focusedIndex = 2 },
                            onPrev = { onUpdateDraft { it.copy(invertY = !it.invertY) } },
                            onNext = { onUpdateDraft { it.copy(invertY = !it.invertY) } },
                            testTagPrefix = "controls_invert_y",
                        )
                        SettingOptionRow(
                            label = "Zona Muerta",
                            valueText = "${draftSettings.deadZonePercent}%",
                            selected = focusedIndex == 3,
                            onSelect = { focusedIndex = 3 },
                            onPrev = { onUpdateDraft { it.copy(deadZonePercent = (it.deadZonePercent - 1).coerceAtLeast(0)) } },
                            onNext = { onUpdateDraft { it.copy(deadZonePercent = (it.deadZonePercent + 1).coerceAtMost(35)) } },
                            testTagPrefix = "controls_deadzone",
                        )
                        SettingOptionRow(
                            label = "Mostrar Controles",
                            valueText = if (draftSettings.showControls) "Activado" else "Desactivado",
                            selected = focusedIndex == 4,
                            onSelect = { focusedIndex = 4 },
                            onPrev = { onUpdateDraft { it.copy(showControls = !it.showControls) } },
                            onNext = { onUpdateDraft { it.copy(showControls = !it.showControls) } },
                            testTagPrefix = "controls_show",
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = onOpenEditor,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LibertyAmber,
                                contentColor = LibertyTextOnAmber,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("open_touch_editor_button"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Abrir Editor Táctil",
                                fontFamily = BarlowCondensedFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                            )
                        }
                    }
                }

                // Right authentic Referencia B controller diagram + pointer callouts
                GlassPanel(
                    modifier = Modifier
                        .weight(0.50f)
                        .fillMaxHeight(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(LibertyObsidian.copy(alpha = 0.55f))
                            .padding(12.dp),
                    ) {
                        if (!draftSettings.showControls) {
                            Text(
                                text = "Controles táctiles ocultos",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LibertyTextMuted,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        } else {
                            // Drawn minimalist gamepad silhouette matching Referencia B
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 30.dp, vertical = 18.dp),
                            ) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val stroke = Stroke(width = 1.8.dp.toPx())
                                val bodyW = size.width * 0.72f
                                val bodyH = size.height * 0.56f
                                val left = cx - bodyW / 2f
                                val top = cy - bodyH / 2f

                                // Shoulder triggers
                                drawRoundRect(
                                    color = LibertyTextSecondary.copy(alpha = 0.55f),
                                    topLeft = Offset(left + bodyW * 0.08f, top - 10.dp.toPx()),
                                    size = Size(bodyW * 0.22f, 10.dp.toPx()),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                    style = stroke,
                                )
                                drawRoundRect(
                                    color = LibertyTextSecondary.copy(alpha = 0.55f),
                                    topLeft = Offset(left + bodyW * 0.70f, top - 10.dp.toPx()),
                                    size = Size(bodyW * 0.22f, 10.dp.toPx()),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                    style = stroke,
                                )

                                // Main rounded controller body
                                val bodyPath = Path().apply {
                                    moveTo(left + bodyW * 0.14f, top)
                                    lineTo(left + bodyW * 0.86f, top)
                                    quadraticTo(left + bodyW, top, left + bodyW, top + bodyH * 0.45f)
                                    quadraticTo(left + bodyW * 1.03f, top + bodyH * 1.05f, left + bodyW * 0.82f, top + bodyH * 1.06f)
                                    quadraticTo(left + bodyW * 0.72f, top + bodyH * 1.05f, left + bodyW * 0.65f, top + bodyH * 0.76f)
                                    lineTo(left + bodyW * 0.35f, top + bodyH * 0.76f)
                                    quadraticTo(left + bodyW * 0.28f, top + bodyH * 1.05f, left + bodyW * 0.18f, top + bodyH * 1.06f)
                                    quadraticTo(left - bodyW * 0.03f, top + bodyH * 1.05f, left, top + bodyH * 0.45f)
                                    quadraticTo(left, top, left + bodyW * 0.14f, top)
                                    close()
                                }
                                drawPath(bodyPath, color = LibertyTextPrimary.copy(alpha = 0.07f))
                                drawPath(bodyPath, color = LibertyTextPrimary.copy(alpha = 0.75f), style = stroke)

                                // D-pad left
                                val dcx = left + bodyW * 0.20f
                                val dcy = top + bodyH * 0.34f
                                val arm = 10.dp.toPx()
                                val thick = 6.dp.toPx()
                                drawRoundRect(
                                    color = LibertyTextPrimary.copy(0.65f),
                                    topLeft = Offset(dcx - thick / 2f, dcy - arm),
                                    size = Size(thick, arm * 2f),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                    style = Stroke(1.3.dp.toPx()),
                                )
                                drawRoundRect(
                                    color = LibertyTextPrimary.copy(0.65f),
                                    topLeft = Offset(dcx - arm, dcy - thick / 2f),
                                    size = Size(arm * 2f, thick),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                    style = Stroke(1.3.dp.toPx()),
                                )

                                // Two analog sticks
                                listOf(0.37f, 0.63f).forEach { frac ->
                                    val sx = left + bodyW * frac
                                    val sy = top + bodyH * 0.54f
                                    drawCircle(LibertyAmber.copy(0.16f), radius = 12.dp.toPx(), center = Offset(sx, sy))
                                    drawCircle(LibertyTextPrimary.copy(0.8f), radius = 12.dp.toPx(), center = Offset(sx, sy), style = Stroke(1.4.dp.toPx()))
                                }

                                // Right face buttons (diamond cluster)
                                val fcx = left + bodyW * 0.80f
                                val fcy = top + bodyH * 0.34f
                                val fr = 10.dp.toPx()
                                listOf(
                                    Offset(fcx, fcy - fr),
                                    Offset(fcx, fcy + fr),
                                    Offset(fcx - fr, fcy),
                                    Offset(fcx + fr, fcy),
                                ).forEach { pt ->
                                    drawCircle(LibertyTextPrimary.copy(0.75f), radius = 4.dp.toPx(), center = pt, style = Stroke(1.2.dp.toPx()))
                                }

                                // Crisp callout lines matching Referencia B
                                val lineColor = LibertyTextSecondary.copy(0.6f)
                                val lw = 1.dp.toPx()
                                drawLine(lineColor, Offset(left + bodyW * 0.16f, top - 10.dp.toPx()), Offset(left - 8.dp.toPx(), top - 10.dp.toPx()), lw)
                                drawLine(lineColor, Offset(left + bodyW * 0.84f, top - 10.dp.toPx()), Offset(left + bodyW + 8.dp.toPx(), top - 10.dp.toPx()), lw)
                                drawLine(lineColor, Offset(dcx - arm - 3.dp.toPx(), dcy), Offset(left - 12.dp.toPx(), dcy), lw)
                                drawLine(lineColor, Offset(fcx + fr + 4.dp.toPx(), fcy + 4.dp.toPx()), Offset(left + bodyW + 10.dp.toPx(), fcy + 4.dp.toPx()), lw)
                                drawLine(lineColor, Offset(fcx + 4.dp.toPx(), fcy + fr + 5.dp.toPx()), Offset(left + bodyW + 8.dp.toPx(), top + bodyH * 0.72f), lw)
                            }

                            // Pointer labels matching Referencia B verbatim
                            Text("Apuntar", style = MaterialTheme.typography.labelSmall, color = LibertyTextPrimary, modifier = Modifier.align(Alignment.TopStart).padding(start = 2.dp, top = 2.dp))
                            Text("Disparar", style = MaterialTheme.typography.labelSmall, color = LibertyTextPrimary, modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp, top = 2.dp))
                            Text("Moverse", style = MaterialTheme.typography.labelSmall, color = LibertyTextPrimary, modifier = Modifier.align(Alignment.CenterStart).padding(bottom = 18.dp))
                            Text("Saltar", style = MaterialTheme.typography.labelSmall, color = LibertyTextPrimary, modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = 12.dp))
                            Text("Agacharse", style = MaterialTheme.typography.labelSmall, color = LibertyTextPrimary, modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 26.dp))
                            Text(
                                text = "${activePreset.controls.count { it.visible }} controles activos · Esquema v${activePreset.schemaVersion}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyTextMuted,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.SQUARE, "Restablecer", testTag = "controls_reset_button", onClick = onReset),
                    LegendAction(LegendKey.CROSS, stringResource(R.string.legend_apply), testTag = "controls_apply_button", onClick = onApply),
                    LegendAction(LegendKey.TRIANGLE, "Editar Táctil", testTag = "controls_legend_edit", onClick = onOpenEditor),
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_back), testTag = "controls_back_button", onClick = onBack),
                ),
            )
        }
    }
}
