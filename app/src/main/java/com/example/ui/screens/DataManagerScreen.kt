package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BackupEntry
import com.example.data.model.SaveSlot
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.EmptyStateNotice
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.LibertyDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyPanelSurface
import com.example.ui.theme.LibertyRed
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary

@Composable
fun DataManagerScreen(
    saves: List<SaveSlot>,
    selectedSave: SaveSlot?,
    backups: List<BackupEntry>,
    onSelectSave: (String) -> Unit,
    onCreateSnapshot: () -> Unit,
    onLoadSave: (SaveSlot) -> Unit,
    onBackupSave: (SaveSlot) -> Unit,
    onDeleteSave: (SaveSlot) -> Unit,
    onRestoreBackup: (BackupEntry) -> Unit,
    onDeleteBackup: (BackupEntry) -> Unit,
    onImportJson: (String, String) -> Unit,
    onExportJsonProvider: () -> String?,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) }
    var confirmDeleteSlot by remember { mutableStateOf<SaveSlot?>(null) }
    var confirmDeleteBackup by remember { mutableStateOf<BackupEntry?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text -> onImportJson(text, uri.lastPathSegment ?: "save.json") }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val payload = onExportJsonProvider() ?: return@rememberLauncherForActivityResult
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
        }
    }

    LibertyBackdrop(
        drawableRes = R.drawable.img_harbor_night,
        contentDescription = stringResource(R.string.cd_harbor_night),
        scrimAlphaLeft = 0.85f,
        scrimAlphaRight = 0.45f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Administrar Datos",
                subtitle = null,
                onBack = onBack,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassPanel(
                    modifier = Modifier
                        .weight(0.38f)
                        .fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        DataActionRow("Guardar Partida", Icons.Filled.Save, activeTab == 0, testTag = "data_save_btn") {
                            activeTab = 0
                            onCreateSnapshot()
                        }
                        DataActionRow("Cargar Partida", Icons.Filled.Restore, false, enabled = selectedSave != null, testTag = "data_load_btn") {
                            selectedSave?.let(onLoadSave)
                        }
                        DataActionRow("Eliminar Partida", Icons.Filled.Delete, false, enabled = selectedSave != null, testTag = "data_delete_btn") {
                            confirmDeleteSlot = selectedSave
                        }
                        DataActionRow("Gestionar Copias", Icons.Filled.Backup, activeTab == 1, enabled = selectedSave != null || backups.isNotEmpty(), testTag = "data_backup_btn") {
                            selectedSave?.let(onBackupSave)
                            activeTab = 1
                        }
                        DataActionRow("Importar JSON", Icons.Filled.FileUpload, false, testTag = "data_import_btn") {
                            importLauncher.launch(arrayOf("application/json", "text/plain"))
                        }
                        DataActionRow("Exportar JSON", Icons.Filled.FileDownload, false, enabled = selectedSave != null, testTag = "data_export_btn") {
                            exportLauncher.launch(selectedSave?.fileName ?: "liberty_save.json")
                        }
                    }
                }

                GlassPanel(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight(),
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TabChip("Partidas (${saves.size})", activeTab == 0, "tab_saves") { activeTab = 0 }
                            TabChip("Copias (${backups.size})", activeTab == 1, "tab_backups") { activeTab = 1 }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (activeTab == 0) {
                            if (saves.isEmpty()) {
                                EmptyStateNotice(
                                    title = "Guarda tu progreso en cualquier momento",
                                    description = "Pulsa Guardar Partida para crear una ranura o importa una copia JSON existente.",
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                    contentPadding = PaddingValues(bottom = 4.dp),
                                ) {
                                    items(saves, key = { it.id }) { slot ->
                                        val selected = slot.id == selectedSave?.id
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(if (selected) LibertyAmber.copy(alpha = 0.22f) else LibertyObsidian.copy(alpha = 0.58f))
                                                .border(1.dp, if (selected) LibertyAmber else LibertyBorderSubtle, RoundedCornerShape(3.dp))
                                                .clickable { onSelectSave(slot.id) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(slot.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = LibertyTextPrimary, maxLines = 1)
                                                Text("${slot.location} · ${slot.sizeBytes} B", style = MaterialTheme.typography.labelSmall, color = LibertyTextMuted)
                                            }
                                            StatusPill(slot.integrity.label, integrityColor(slot.integrity))
                                        }
                                    }
                                }
                            }
                        } else {
                            if (backups.isEmpty()) {
                                EmptyStateNotice(
                                    title = "Sin copias de seguridad",
                                    description = "Selecciona una partida y pulsa Gestionar Copias para respaldarla.",
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    items(backups, key = { it.fileName }) { bk ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(LibertyObsidian.copy(alpha = 0.58f), RoundedCornerShape(3.dp))
                                                .border(0.6.dp, LibertyBorderSubtle, RoundedCornerShape(3.dp))
                                                .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(bk.fileName, style = MaterialTheme.typography.labelMedium, color = LibertyTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${bk.sizeBytes} B · ${bk.integrity.label}", style = MaterialTheme.typography.labelSmall, color = integrityColor(bk.integrity))
                                            }
                                            IconButton(onClick = { onRestoreBackup(bk) }) {
                                                Icon(Icons.Filled.Restore, contentDescription = "Restaurar", tint = LibertyAmber, modifier = Modifier.size(20.dp))
                                            }
                                            IconButton(onClick = { confirmDeleteBackup = bk }) {
                                                Icon(Icons.Filled.Delete, contentDescription = "Eliminar", tint = LibertyRed, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_back), testTag = "data_back_button", onClick = onBack),
                ),
            )
        }
    }

    confirmDeleteSlot?.let { slot ->
        LibertyDialog(
            title = "Eliminar partida",
            body = "¿Eliminar '${slot.title}' de forma permanente?",
            confirmText = "Eliminar",
            isDestructive = true,
            onConfirm = {
                onDeleteSave(slot)
                confirmDeleteSlot = null
            },
            onDismiss = { confirmDeleteSlot = null },
        )
    }

    confirmDeleteBackup?.let { bk ->
        LibertyDialog(
            title = "Eliminar copia",
            body = "¿Eliminar la copia '${bk.fileName}'?",
            confirmText = "Eliminar",
            isDestructive = true,
            onConfirm = {
                onDeleteBackup(bk)
                confirmDeleteBackup = null
            },
            onDismiss = { confirmDeleteBackup = null },
        )
    }
}

@Composable
private fun DataActionRow(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    enabled: Boolean = true,
    testTag: String,
    onClick: () -> Unit,
) {
    val bg = if (highlighted) LibertyAmber else LibertyPanelSurface
    val contentColor = when {
        highlighted -> LibertyTextOnAmber
        enabled -> LibertyTextPrimary
        else -> LibertyTextMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(bg)
            .border(if (highlighted) 0.dp else 0.5.dp, LibertyBorderSubtle, RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontFamily = BarlowCondensedFamily, fontWeight = FontWeight.SemiBold, color = contentColor, maxLines = 1)
    }
}

@Composable
private fun TabChip(label: String, active: Boolean, testTag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(if (active) LibertyAmber else LibertyPanelSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) LibertyTextOnAmber else Color.White)
    }
}
