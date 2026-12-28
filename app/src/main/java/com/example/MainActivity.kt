package com.example

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppScreen
import com.example.data.model.EngineConfig
import com.example.data.engine.MotorSaveRepository
import com.example.engine.GameSessionState
import com.example.ui.components.LibertyDialog
import com.example.ui.game.GameHostScreen
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.ContinueGameScreen
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.DataManagerScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.MainMenuScreen
import com.example.ui.screens.NewGameScreen
import com.example.ui.screens.PerformanceScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TouchEditorScreen
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyPanelElevated
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTheme
import com.example.ui.viewmodel.LauncherViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        setContent {
            LibertyTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                LaunchedEffect(
                    state.savedConfig.borderlessFullscreen,
                    state.savedConfig.selectedDisplayModeId,
                    state.savedConfig.fpsLimit,
                ) {
                    applyWindowDisplayPreferences(state.savedConfig)
                }

                LibertyLauncherApp(
                    viewModel = viewModel,
                    onRequestExit = {
                        viewModel.telemetry.stop()
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyWindowDisplayPreferences(viewModel.uiState.value.savedConfig)
        viewModel.telemetry.start()
    }

    override fun onPause() {
        viewModel.telemetry.stop()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && viewModel.uiState.value.savedConfig.borderlessFullscreen) {
            applyBorderlessFullscreen(true)
        }
    }

    private fun applyWindowDisplayPreferences(config: EngineConfig) {
        applyBorderlessFullscreen(config.borderlessFullscreen)
        val params = window.attributes
        params.preferredDisplayModeId =
            if (config.selectedDisplayModeId == EngineConfig.DISPLAY_MODE_AUTO) 0 else config.selectedDisplayModeId
        params.preferredRefreshRate = if (config.fpsLimit.value > 0) config.fpsLimit.value.toFloat() else 0f
        window.attributes = params
    }

    private fun applyBorderlessFullscreen(enabled: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun LibertyLauncherApp(
    viewModel: LauncherViewModel,
    onRequestExit: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetrySnapshot.collectAsStateWithLifecycle()
    val gameBootReady by viewModel.gameBootReady.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionController.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = state.currentScreen,
            animationSpec = tween(durationMillis = 180),
            label = "screen_transition",
        ) { screen ->
            when (screen) {
                AppScreen.MAIN_MENU -> MainMenuScreen(
                    selectedItem = state.selectedMenuItem,
                    vulkanSupported = state.deviceInfo?.vulkanSupported == true,
                    onActivateItem = viewModel::activateMainMenuItem,
                )

                AppScreen.CONTINUE_GAME -> ContinueGameScreen(
                    saves = state.saveSlots,
                    selectedSave = state.selectedSave,
                    // Gate REAL (C-2): abierto solo con la librería del motor dlopen'd;
                    // sin ella el botón permanece deshabilitado, como hasta ahora.
                    canBootNative = gameBootReady,
                    onSelectSave = viewModel::selectSave,
                    onLoadSave = viewModel::bootSelectedSave,
                    onGoToNewGame = { viewModel.navigateTo(AppScreen.NEW_GAME) },
                    onBack = viewModel::navigateBack,
                )

                AppScreen.NEW_GAME -> NewGameScreen(
                    onStartCampaign = viewModel::createNewCampaignSave,
                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) },
                    gameContentStatus = state.gameContentStatus,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.SETTINGS -> SettingsScreen(
                    config = state.draftConfig,
                    dirty = state.configDirty,
                    displayModes = state.displayModes,
                    onUpdateDraft = viewModel::updateDraftConfig,
                    onApply = viewModel::applyConfig,
                    onReset = viewModel::resetConfigToDefault,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.PERFORMANCE -> PerformanceScreen(
                    telemetry = telemetry,
                    deviceInfo = state.deviceInfo,
                    cacheBytesText = state.cacheBytesText,
                    diagnosticJson = state.diagnosticJson,
                    // Telemetría del juego separada de la del launcher (C-3d, R11):
                    // ventana real del frame counter nativo del bridge.
                    engineStats = (sessionState as? GameSessionState.Active)?.latestStats,
                    engineStatusText = (sessionState as? GameSessionState.Active)?.statusText,
                    onGenerateDiagnostic = viewModel::generateDiagnosticReport,
                    onDismissDiagnostic = viewModel::dismissDiagnosticModal,
                    onCopyDiagnostic = viewModel::copyDiagnosticToClipboard,
                    onClearCache = viewModel::clearAppCache,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.CONTROLS -> ControlsScreen(
                    presetStore = state.presetStore,
                    draftSettings = state.draftControlSettings,
                    dirty = state.controlSettingsDirty,
                    onUpdateDraft = viewModel::updateDraftControlSettings,
                    onSelectPreset = viewModel::selectEditorPreset,
                    onOpenEditor = { viewModel.navigateTo(AppScreen.TOUCH_EDITOR) },
                    onApply = viewModel::applyControlSettings,
                    onReset = viewModel::resetControlsToDefault,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.TOUCH_EDITOR -> TouchEditorScreen(
                    presetStore = state.presetStore,
                    editorPresetId = state.editorPresetId,
                    editorControls = state.editorControls,
                    selectedControlId = state.editorSelectedControl,
                    gridSnap = state.editorGridSnap,
                    dirty = state.editorDirty,
                    onSelectControl = viewModel::selectEditorControl,
                    onMoveControl = viewModel::moveEditorControl,
                    onUpdateSelectedStyle = viewModel::updateSelectedControlStyle,
                    onToggleGridSnap = viewModel::toggleEditorGridSnap,
                    onSave = viewModel::saveCurrentEditorPreset,
                    onSelectPreset = viewModel::selectEditorPreset,
                    onCreatePreset = viewModel::createNewPreset,
                    onDuplicatePreset = viewModel::duplicatePreset,
                    onRenamePreset = viewModel::renamePreset,
                    onDeletePreset = viewModel::deletePreset,
                    onRestoreDefault = viewModel::restoreDefaultEditorLayout,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.DATA_MANAGER -> DataManagerScreen(
                    // Solo ranuras del launcher: el gestor opera JSON privado con
                    // hash/backup; los saves REALES del motor se administran desde
                    // el propio juego (C-3f añadirá backups reales de motor).
                    saves = state.saveSlots.filter {
                        it.source != MotorSaveRepository.SOURCE_TAG
                    },
                    selectedSave = state.selectedSave?.takeIf {
                        it.source != MotorSaveRepository.SOURCE_TAG
                    },
                    backups = state.backups,
                    onSelectSave = viewModel::selectSave,
                    onCreateSnapshot = viewModel::createSnapshotSave,
                    onLoadSave = viewModel::loadSelectedSave,
                    onBackupSave = viewModel::backupSlot,
                    onDeleteSave = viewModel::deleteSlot,
                    onRestoreBackup = viewModel::restoreBackup,
                    onDeleteBackup = viewModel::deleteBackup,
                    onImportJson = viewModel::importSaveJson,
                    onExportJsonProvider = viewModel::exportSelectedSaveJson,
                    onBack = viewModel::navigateBack,
                )

                AppScreen.ABOUT -> AboutScreen(
                    onBack = viewModel::navigateBack,
                )

                AppScreen.DIAGNOSTICS -> DiagnosticsScreen(
                    viewModel = viewModel,
                    onBack = viewModel::navigateBack,
                )

                // Anfitrión del juego (C-2): SurfaceView + ciclo de vida + cierre
                // ordenado + overlay táctil real (C-3e). Solo es alcanzable cuando
                // el gate de arranque está abierto; sin motor empaquetado la
                // navegación nunca llega aquí.
                AppScreen.GAME -> GameHostScreen(
                    controller = viewModel.sessionController,
                    preset = state.presetStore.activePreset,
                    controlSettings = state.presetStore.settings,
                    onPadChange = viewModel::setGamePad,
                    onExit = { viewModel.navigateTo(AppScreen.MAIN_MENU) },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp, start = 24.dp, end = 24.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = LibertyPanelElevated,
                contentColor = LibertyTextPrimary,
                actionColor = LibertyAmber,
            )
        }
    }

    if (state.showExitDialog) {
        LibertyDialog(
            title = "Salir",
            body = "¿Deseas cerrar Liberty IV?",
            confirmText = "Salir",
            dismissText = "Cancelar",
            onConfirm = {
                viewModel.dismissExitDialog()
                onRequestExit()
            },
            onDismiss = viewModel::dismissExitDialog,
        )
    }
}
