package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.ControlId
import com.example.data.model.ControlShape
import com.example.data.model.TouchControlItem
import com.example.data.model.TouchPreset
import com.example.data.model.TouchPresetStoreState
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.LibertyDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBorderAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyGreen
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyPanelElevated
import com.example.ui.theme.LibertyPanelGlass
import com.example.ui.theme.LibertyRed
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary
import kotlin.math.roundToInt

/**
 * Full-screen interactive Touch Controls Editor (Anexo v3.0 Sections C & D):
 * - Separated edit mode inside safe areas (respects display cutouts)
 * - Individual drag-and-drop for every control using normalized [0..1] coordinates
 * - Real-time scale & opacity editing for selected control
 * - Grid snap toggle
 * - Multi-preset manager (create, duplicate, rename, delete, switch, restore default)
 */
@Composable
fun TouchEditorScreen(
    presetStore: TouchPresetStoreState,
    editorPresetId: String?,
    editorControls: List<TouchControlItem>,
    selectedControlId: ControlId?,
    gridSnap: Boolean,
    dirty: Boolean,
    onSelectControl: (ControlId) -> Unit,
    onMoveControl: (ControlId, Float, Float) -> Unit,
    onUpdateSelectedStyle: (scale: Float?, opacity: Float?, visible: Boolean?) -> Unit,
    onToggleGridSnap: () -> Unit,
    onSave: (refWidth: Int, refHeight: Int) -> Unit,
    onSelectPreset: (String) -> Unit,
    onCreatePreset: (name: String, refWidth: Int, refHeight: Int) -> Unit,
    onDuplicatePreset: (String) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onRestoreDefault: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var showPresetsDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<TouchPreset?>(null) }
    var deleteTarget by remember { mutableStateOf<TouchPreset?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var showInspector by remember { mutableStateOf(true) }

    var lastCanvasWidthPx by remember { mutableStateOf(1920) }
    var lastCanvasHeightPx by remember { mutableStateOf(1080) }

    val activePreset = presetStore.presets.firstOrNull { it.id == editorPresetId } ?: presetStore.activePreset
    val selectedControl = editorControls.firstOrNull { it.id == selectedControlId }

    LibertyBackdrop(
        drawableRes = R.drawable.img_city_avenue,
        contentDescription = stringResource(R.string.cd_city_avenue),
        scrimAlphaLeft = 0.78f,
        scrimAlphaRight = 0.68f,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout),
        ) {
            val density = LocalDensity.current
            val areaWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val areaHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
            lastCanvasWidthPx = areaWidthPx.roundToInt()
            lastCanvasHeightPx = areaHeightPx.roundToInt()

            // Safe zone guide + optional snap grid
            Canvas(modifier = Modifier.fillMaxSize()) {
                val safeLeft = size.width * TouchControlItem.MIN_NORM_MARGIN
                val safeTop = size.height * TouchControlItem.MIN_NORM_MARGIN
                val safeW = size.width * (TouchControlItem.MAX_NORM_MARGIN - TouchControlItem.MIN_NORM_MARGIN)
                val safeH = size.height * (TouchControlItem.MAX_NORM_MARGIN - TouchControlItem.MIN_NORM_MARGIN)

                drawRect(
                    color = LibertyAmber.copy(alpha = 0.25f),
                    topLeft = Offset(safeLeft, safeTop),
                    size = androidx.compose.ui.geometry.Size(safeW, safeH),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )

                if (gridSnap) {
                    val step = 20
                    for (i in 1 until step) {
                        val gx = size.width * (i.toFloat() / step)
                        val gy = size.height * (i.toFloat() / step)
                        drawLine(Color.White.copy(alpha = 0.08f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                        drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, gy), Offset(size.width, gy), 1f)
                    }
                }
            }

            // Individually draggable controls
            editorControls.forEach { item ->
                val isSelected = item.id == selectedControlId
                val baseSizeDp = when (item.id.shape) {
                    ControlShape.JOYSTICK -> 96.dp
                    ControlShape.CIRCLE -> 56.dp
                    ControlShape.PILL -> 84.dp
                }
                val baseHeightDp = when (item.id.shape) {
                    ControlShape.JOYSTICK -> 96.dp
                    ControlShape.CIRCLE -> 56.dp
                    ControlShape.PILL -> 48.dp
                }
                val widthPx = with(density) { (baseSizeDp * item.scale).toPx() }
                val heightPx = with(density) { (baseHeightDp * item.scale).toPx() }
                val centerXPx = item.x * areaWidthPx
                val centerYPx = item.y * areaHeightPx

                DraggableControlChip(
                    item = item,
                    selected = isSelected,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (centerXPx - widthPx / 2f).roundToInt(),
                                y = (centerYPx - heightPx / 2f).roundToInt(),
                            )
                        }
                        .size(
                            width = (baseSizeDp * item.scale).coerceAtLeast(48.dp),
                            height = (baseHeightDp * item.scale).coerceAtLeast(48.dp),
                        )
                        .pointerInput(item.id, areaWidthPx, areaHeightPx, gridSnap) {
                            detectDragGestures(
                                onDragStart = { onSelectControl(item.id) },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val newX = item.x + (dragAmount.x / areaWidthPx)
                                    val newY = item.y + (dragAmount.y / areaHeightPx)
                                    onMoveControl(item.id, newX, newY)
                                },
                            )
                        }
                        .clickable { onSelectControl(item.id) }
                        .testTag("editor_control_${item.id.name.lowercase()}"),
                )
            }

            // Compact top floating toolbar
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                color = LibertyPanelGlass,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, LibertyBorderAmber.copy(alpha = 0.6f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_exit_button")) {
                        Icon(Icons.Filled.Close, contentDescription = "Salir del editor", tint = LibertyTextPrimary)
                    }
                    Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = activePreset.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = LibertyAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        StatusPill(
                            text = if (dirty) "Sin guardar" else "Guardado",
                            color = if (dirty) LibertyAmber else LibertyGreen,
                        )
                    }
                    IconButton(
                        onClick = onToggleGridSnap,
                        modifier = Modifier.testTag("editor_grid_button"),
                    ) {
                        Icon(
                            Icons.Filled.GridOn,
                            contentDescription = "Ajuste a cuadrícula",
                            tint = if (gridSnap) LibertyAmber else LibertyTextSecondary,
                        )
                    }
                    IconButton(
                        onClick = { showInspector = !showInspector },
                        modifier = Modifier.testTag("editor_inspector_toggle"),
                    ) {
                        Icon(
                            Icons.Filled.Tune,
                            contentDescription = "Mostrar u ocultar ajustes del botón",
                            tint = if (showInspector) LibertyAmber else LibertyTextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = { showPresetsDialog = true },
                        border = BorderStroke(1.dp, LibertyBorderSubtle),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("editor_presets_button"),
                    ) {
                        Text("Presets", color = LibertyTextPrimary, fontFamily = BarlowCondensedFamily, fontSize = 14.sp)
                    }
                    IconButton(
                        onClick = { showRestoreConfirm = true },
                        modifier = Modifier.testTag("editor_restore_button"),
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = "Restaurar predeterminado", tint = LibertyTextSecondary)
                    }
                    Button(
                        onClick = { onSave(lastCanvasWidthPx, lastCanvasHeightPx) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LibertyAmber,
                            contentColor = LibertyTextOnAmber,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("editor_save_button"),
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Guardar", fontFamily = BarlowCondensedFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }

            // Collapsible bottom floating inspector for selected control
            if (showInspector && selectedControl != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp, start = 16.dp, end = 16.dp),
                    color = LibertyPanelGlass,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, LibertyBorderSubtle),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(modifier = Modifier.width(120.dp)) {
                            Text(
                                text = selectedControl.id.defaultLabel.uppercase(),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = LibertyAmber,
                                maxLines = 1,
                            )
                            Text(
                                text = "X ${"%.2f".format(selectedControl.x)} · Y ${"%.2f".format(selectedControl.y)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyTextMuted,
                            )
                        }
                        Column(modifier = Modifier.width(140.dp)) {
                            Text(
                                "Tamaño ${"%.2f".format(selectedControl.scale)}×",
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyTextSecondary,
                            )
                            Slider(
                                value = selectedControl.scale,
                                onValueChange = { onUpdateSelectedStyle(it, null, null) },
                                valueRange = TouchControlItem.MIN_SCALE..TouchControlItem.MAX_SCALE,
                                colors = SliderDefaults.colors(thumbColor = LibertyAmber, activeTrackColor = LibertyAmber),
                                modifier = Modifier.height(26.dp).testTag("editor_scale_slider"),
                            )
                        }
                        Column(modifier = Modifier.width(140.dp)) {
                            Text(
                                "Opacidad ${(selectedControl.opacity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = LibertyTextSecondary,
                            )
                            Slider(
                                value = selectedControl.opacity,
                                onValueChange = { onUpdateSelectedStyle(null, it, null) },
                                valueRange = TouchControlItem.MIN_OPACITY..TouchControlItem.MAX_OPACITY,
                                colors = SliderDefaults.colors(thumbColor = LibertyAmber, activeTrackColor = LibertyAmber),
                                modifier = Modifier.height(26.dp).testTag("editor_opacity_slider"),
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Preset Management Dialog ----
    if (showPresetsDialog) {
        AlertDialog(
            onDismissRequest = { showPresetsDialog = false },
            containerColor = LibertyPanelElevated,
            title = {
                Text("GESTOR DE PRESETS", style = MaterialTheme.typography.titleLarge, color = LibertyAmber)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presetStore.presets.forEach { preset ->
                        val active = preset.id == activePreset.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) LibertyAmber.copy(alpha = 0.2f) else LibertyObsidian.copy(alpha = 0.65f),
                                    RoundedCornerShape(4.dp),
                                )
                                .border(
                                    1.dp,
                                    if (active) LibertyAmber else LibertyBorderSubtle,
                                    RoundedCornerShape(4.dp),
                                )
                                .clickable {
                                    onSelectPreset(preset.id)
                                    showPresetsDialog = false
                                }
                                .padding(start = 10.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    preset.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) LibertyAmber else LibertyTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${preset.refWidth}×${preset.refHeight} · ${if (preset.isBuiltIn) "Base" else "Personalizado"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LibertyTextMuted,
                                )
                            }
                            IconButton(onClick = { onDuplicatePreset(preset.id) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicar", tint = LibertyTextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { renameTarget = preset }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Renombrar", tint = LibertyTextSecondary, modifier = Modifier.size(18.dp))
                            }
                            if (!preset.isBuiltIn) {
                                IconButton(onClick = { deleteTarget = preset }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Eliminar", tint = LibertyRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPresetsDialog = false
                        showCreateDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LibertyAmber, contentColor = LibertyTextOnAmber),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("preset_new_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Nuevo Preset")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showPresetsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cerrar", color = LibertyTextSecondary)
                }
            },
        )
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = LibertyPanelElevated,
            title = { Text("NUEVO PRESET", style = MaterialTheme.typography.titleLarge, color = LibertyAmber) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("preset_name_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreatePreset(name, lastCanvasWidthPx, lastCanvasHeightPx)
                        showCreateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LibertyAmber, contentColor = LibertyTextOnAmber),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("preset_create_confirm"),
                ) {
                    Text("Crear y Activar")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancelar", color = LibertyTextSecondary)
                }
            },
        )
    }

    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = LibertyPanelElevated,
            title = { Text("RENOMBRAR PRESET", style = MaterialTheme.typography.titleLarge, color = LibertyAmber) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nuevo nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenamePreset(target.id, name)
                        renameTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LibertyAmber, contentColor = LibertyTextOnAmber),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { renameTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancelar", color = LibertyTextSecondary)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        LibertyDialog(
            title = "Eliminar preset",
            body = "¿Eliminar '${target.name}' de forma permanente? Esta acción no afecta a otros presets.",
            confirmText = "Eliminar",
            isDestructive = true,
            onConfirm = {
                onDeletePreset(target.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }

    if (showRestoreConfirm) {
        LibertyDialog(
            title = "Restaurar layout predeterminado",
            body = "Se restablecerá 'Táctil Predeterminado' a sus coordenadas originales seguras y quedará activo.",
            confirmText = "Restaurar",
            onConfirm = {
                onRestoreDefault()
                showRestoreConfirm = false
            },
            onDismiss = { showRestoreConfirm = false },
        )
    }
}

@Composable
private fun DraggableControlChip(
    item: TouchControlItem,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = when (item.id.shape) {
        ControlShape.JOYSTICK, ControlShape.CIRCLE -> CircleShape
        ControlShape.PILL -> RoundedCornerShape(24.dp)
    }
    val borderColor = if (selected) LibertyAmber else LibertyTextPrimary.copy(alpha = 0.78f * item.opacity)
    val bgColor = if (selected) {
        LibertyAmber.copy(alpha = 0.25f * item.opacity)
    } else {
        LibertyObsidian.copy(alpha = 0.52f * item.opacity)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(width = if (selected) 2.dp else 1.3.dp, color = borderColor, shape = shape),
        contentAlignment = Alignment.Center,
    ) {
        if (item.id.shape == ControlShape.JOYSTICK) {
            Box(
                modifier = Modifier
                    .size(34.dp * item.scale)
                    .clip(CircleShape)
                    .background(borderColor.copy(alpha = 0.45f)),
            )
        }
        Text(
            text = item.id.shortCode,
            fontFamily = BarlowCondensedFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = if (selected) LibertyAmber else LibertyTextPrimary.copy(alpha = item.opacity),
        )
    }
}
