package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.SaveIntegrity
import com.example.data.model.SaveSlot
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.EmptyStateNotice
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.StatusPill
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyGreen
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyOrange
import com.example.ui.theme.LibertyPanelSurface
import com.example.ui.theme.LibertyRed
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ContinueGameScreen(
    saves: List<SaveSlot>,
    selectedSave: SaveSlot?,
    canBootNative: Boolean,
    onSelectSave: (String) -> Unit,
    onLoadSave: (SaveSlot) -> Unit,
    onGoToNewGame: () -> Unit,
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
                title = "Continuar Partida",
                subtitle = "${saves.size} ranura(s) real(es) en almacenamiento privado",
                onBack = onBack,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Left save list matching Referencia B
                GlassPanel(
                    modifier = Modifier
                        .weight(0.52f)
                        .fillMaxHeight(),
                ) {
                    if (saves.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            EmptyStateNotice(
                                title = "Sin partidas guardadas",
                                description = "No se muestran datos ficticios. Crea una ranura inicial desde Nueva Partida o importa un archivo JSON real en Administrar Datos.",
                            )
                            Button(
                                onClick = onGoToNewGame,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LibertyAmber,
                                    contentColor = LibertyTextOnAmber,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("empty_go_new_game_button"),
                            ) {
                                Text("Crear Ranura Inicial", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(saves, key = { it.id }) { slot ->
                                SaveSlotRow(
                                    slot = slot,
                                    selected = slot.id == selectedSave?.id,
                                    onClick = { onSelectSave(slot.id) },
                                )
                            }
                        }
                    }
                }

                // Right preview pane matching Referencia B
                GlassPanel(
                    modifier = Modifier
                        .weight(0.48f)
                        .fillMaxHeight(),
                    borderColor = if (selectedSave != null) LibertyBorderAmber.copy(alpha = 0.55f) else LibertyBorderSubtle,
                ) {
                    if (selectedSave == null) {
                        EmptyStateNotice(
                            title = "Vista previa",
                            description = "Selecciona una ranura real para inspeccionar su integridad SHA-256 y metadatos.",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val imgRes = if (selectedSave.thumbnailVariant % 2 == 0) {
                            R.drawable.img_liberty_hero
                        } else {
                            R.drawable.img_city_avenue
                        }
                        val previewPainter = if (LocalInspectionMode.current) painterResource(imgRes) else null

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 7.5f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .border(1.dp, LibertyBorderSubtle, RoundedCornerShape(4.dp)),
                            ) {
                                AsyncImage(
                                    model = imgRes,
                                    contentDescription = selectedSave.title,
                                    placeholder = previewPainter,
                                    error = previewPainter,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                StatusPill(
                                    text = selectedSave.integrity.label,
                                    color = integrityColor(selectedSave.integrity),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = selectedSave.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = LibertyAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${selectedSave.chapter} · ${selectedSave.location}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LibertyTextPrimary,
                            )
                            Spacer(Modifier.height(8.dp))
                            MetadataLine("Archivo", selectedSave.fileName)
                            MetadataLine("Tamaño", "${selectedSave.sizeBytes} bytes")
                            MetadataLine("Progreso", "%.1f%%".format(selectedSave.progressPercent))
                            MetadataLine("SHA-256", selectedSave.sha256.take(18) + "…")
                            MetadataLine("Origen", selectedSave.source)
                        }
                    }
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(
                        key = LegendKey.CROSS,
                        label = stringResource(R.string.legend_select),
                        enabled = canBootNative && selectedSave != null,
                        testTag = "continue_load_button",
                        onClick = { selectedSave?.let(onLoadSave) },
                    ),
                    LegendAction(
                        key = LegendKey.CIRCLE,
                        label = stringResource(R.string.legend_back),
                        testTag = "continue_back_button",
                        onClick = onBack,
                    ),
                ),
            )
        }
    }
}

@Composable
private fun SaveSlotRow(
    slot: SaveSlot,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) LibertyAmber else LibertyPanelSurface
    val primaryText = if (selected) LibertyTextOnAmber else LibertyTextPrimary
    val subText = if (selected) LibertyTextOnAmber.copy(alpha = 0.78f) else LibertyTextSecondary
    val thumbRes = if (slot.thumbnailVariant % 2 == 0) R.drawable.img_liberty_hero else R.drawable.img_city_avenue
    val previewPainter = if (LocalInspectionMode.current) painterResource(thumbRes) else null
    val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(slot.timestampMs))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .border(
                BorderStroke(if (selected) 0.dp else 0.6.dp, LibertyBorderSubtle),
                RoundedCornerShape(3.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp)
            .testTag("save_slot_${slot.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = thumbRes,
            contentDescription = null,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(86.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(LibertyObsidian),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = slot.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = slot.location,
                style = MaterialTheme.typography.bodyMedium,
                color = subText,
                maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = dateStr,
                style = MaterialTheme.typography.labelSmall,
                color = subText,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "%.1f%%".format(slot.progressPercent),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = primaryText,
            )
        }
    }
}

@Composable
private fun MetadataLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = LibertyTextMuted)
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = LibertyTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun integrityColor(integrity: SaveIntegrity) = when (integrity) {
    SaveIntegrity.VALID -> LibertyGreen
    SaveIntegrity.BACKUP_RECOVERED -> LibertyOrange
    SaveIntegrity.MISSING_HASH -> LibertyAmber
    SaveIntegrity.CORRUPT -> LibertyRed
}
