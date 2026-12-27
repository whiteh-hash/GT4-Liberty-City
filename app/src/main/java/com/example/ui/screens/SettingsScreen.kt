package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DisplayModeOption
import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.QualityLevel
import com.example.data.model.VulkanBackendOption
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.SettingOptionRow
import com.example.ui.components.StatusPill
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyGreen

@Composable
fun SettingsScreen(
    config: EngineConfig,
    dirty: Boolean,
    displayModes: List<DisplayModeOption>,
    onUpdateDraft: ((EngineConfig) -> EngineConfig) -> Unit,
    onApply: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var focusedIndex by remember { mutableIntStateOf(0) }

    val resolutionLabels = remember(displayModes) {
        buildList {
            add(EngineConfig.DISPLAY_MODE_AUTO to "Automática")
            displayModes.forEach { mode -> add(mode.modeId to mode.label) }
        }
    }
    val currentResIdx = resolutionLabels.indexOfFirst { it.first == config.selectedDisplayModeId }.coerceAtLeast(0)
    val currentResLabel = resolutionLabels[currentResIdx].second

    LibertyBackdrop(
        drawableRes = R.drawable.img_city_avenue,
        contentDescription = stringResource(R.string.cd_city_avenue),
        scrimAlphaLeft = 0.72f,
        scrimAlphaRight = 0.08f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Configuración Gráfica",
                subtitle = null,
                onBack = onBack,
                trailing = {
                    if (dirty) {
                        StatusPill(text = "Sin guardar", color = LibertyAmber)
                    } else {
                        StatusPill(text = "Guardado", color = LibertyGreen)
                    }
                },
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                val rowH = ((maxHeight - 16.dp) / 9f).coerceIn(28.dp, 42.dp)
                Row(modifier = Modifier.fillMaxSize()) {
                    GlassPanel(
                        modifier = Modifier
                            .weight(0.60f)
                            .fillMaxHeight(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SettingOptionRow(
                                label = "Resolución",
                                valueText = currentResLabel,
                                selected = focusedIndex == 0,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 0 },
                                onPrev = {
                                    val next = (currentResIdx - 1 + resolutionLabels.size) % resolutionLabels.size
                                    onUpdateDraft { it.copy(selectedDisplayModeId = resolutionLabels[next].first) }
                                },
                                onNext = {
                                    val next = (currentResIdx + 1) % resolutionLabels.size
                                    onUpdateDraft { it.copy(selectedDisplayModeId = resolutionLabels[next].first) }
                                },
                                testTagPrefix = "setting_resolution",
                            )
                            SettingOptionRow(
                                label = "Pantalla Completa",
                                valueText = if (config.borderlessFullscreen) "Activado" else "Desactivado",
                                selected = focusedIndex == 1,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 1 },
                                onPrev = { onUpdateDraft { it.copy(borderlessFullscreen = !it.borderlessFullscreen) } },
                                onNext = { onUpdateDraft { it.copy(borderlessFullscreen = !it.borderlessFullscreen) } },
                                testTagPrefix = "setting_fullscreen",
                            )
                            SettingOptionRow(
                                label = "Límite de FPS",
                                valueText = config.fpsLimit.label,
                                selected = focusedIndex == 2,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 2 },
                                onPrev = { onUpdateDraft { it.copy(fpsLimit = cyclePrev(FpsLimitOption.entries, it.fpsLimit)) } },
                                onNext = { onUpdateDraft { it.copy(fpsLimit = cycleNext(FpsLimitOption.entries, it.fpsLimit)) } },
                                testTagPrefix = "setting_fps",
                            )
                            SettingOptionRow(
                                label = "Calidad de Renderizado",
                                valueText = config.renderQuality.label,
                                selected = focusedIndex == 3,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 3 },
                                onPrev = { onUpdateDraft { it.copy(renderQuality = cyclePrev(QualityLevel.entries, it.renderQuality)) } },
                                onNext = { onUpdateDraft { it.copy(renderQuality = cycleNext(QualityLevel.entries, it.renderQuality)) } },
                                testTagPrefix = "setting_render_quality",
                            )
                            SettingOptionRow(
                                label = "Sombras",
                                valueText = config.shadows.label,
                                selected = focusedIndex == 4,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 4 },
                                onPrev = { onUpdateDraft { it.copy(shadows = cyclePrev(QualityLevel.entries, it.shadows)) } },
                                onNext = { onUpdateDraft { it.copy(shadows = cycleNext(QualityLevel.entries, it.shadows)) } },
                                testTagPrefix = "setting_shadows",
                            )
                            SettingOptionRow(
                                label = "Texturas",
                                valueText = config.textures.label,
                                selected = focusedIndex == 5,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 5 },
                                onPrev = { onUpdateDraft { it.copy(textures = cyclePrev(QualityLevel.entries, it.textures)) } },
                                onNext = { onUpdateDraft { it.copy(textures = cycleNext(QualityLevel.entries, it.textures)) } },
                                testTagPrefix = "setting_textures",
                            )
                            SettingOptionRow(
                                label = "Efectos Visuales",
                                valueText = config.visualEffects.label,
                                selected = focusedIndex == 6,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 6 },
                                onPrev = { onUpdateDraft { it.copy(visualEffects = cyclePrev(QualityLevel.entries, it.visualEffects)) } },
                                onNext = { onUpdateDraft { it.copy(visualEffects = cycleNext(QualityLevel.entries, it.visualEffects)) } },
                                testTagPrefix = "setting_vfx",
                            )
                            SettingOptionRow(
                                label = "Distancia de Dibujo",
                                valueText = config.drawDistance.label,
                                selected = focusedIndex == 7,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 7 },
                                onPrev = { onUpdateDraft { it.copy(drawDistance = cyclePrev(QualityLevel.entries, it.drawDistance)) } },
                                onNext = { onUpdateDraft { it.copy(drawDistance = cycleNext(QualityLevel.entries, it.drawDistance)) } },
                                testTagPrefix = "setting_draw_distance",
                            )
                            SettingOptionRow(
                                label = "Vulkan",
                                valueText = config.vulkanBackend.label,
                                selected = focusedIndex == 8,
                                rowHeight = rowH,
                                onSelect = { focusedIndex = 8 },
                                onPrev = { onUpdateDraft { it.copy(vulkanBackend = cyclePrev(VulkanBackendOption.entries, it.vulkanBackend)) } },
                                onNext = { onUpdateDraft { it.copy(vulkanBackend = cycleNext(VulkanBackendOption.entries, it.vulkanBackend)) } },
                                testTagPrefix = "setting_vulkan",
                            )
                        }
                    }
                    // Open right space showcases the golden police avenue & bridge just like Referencia B
                    Spacer(Modifier.weight(0.40f))
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.SQUARE, stringResource(R.string.legend_reset), testTag = "settings_reset_button", onClick = onReset),
                    LegendAction(LegendKey.CROSS, stringResource(R.string.legend_apply), testTag = "settings_apply_button", onClick = onApply),
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_back), testTag = "settings_back_button", onClick = onBack),
                ),
            )
        }
    }
}

private fun <T> cycleNext(values: List<T>, current: T): T =
    values[(values.indexOf(current).coerceAtLeast(0) + 1) % values.size]

private fun <T> cyclePrev(values: List<T>, current: T): T =
    values[(values.indexOf(current).coerceAtLeast(0) - 1 + values.size) % values.size]
