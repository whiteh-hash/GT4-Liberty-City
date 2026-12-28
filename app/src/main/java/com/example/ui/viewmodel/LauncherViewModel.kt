package com.example.ui.viewmodel

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.engine.DeviceCapabilities
import com.example.data.engine.DeviceInfo
import com.example.data.engine.EngineLogCapture
import com.example.data.engine.GameContentValidator
import com.example.data.engine.MotorSaveRepository
import com.example.data.engine.RealTelemetryMonitor
import com.example.data.engine.SwitchWriter
import com.example.data.model.AppScreen
import com.example.data.model.AuditEvent
import com.example.data.model.BackupEntry
import com.example.data.model.ControlGlobalSettings
import com.example.data.model.ControlId
import com.example.data.model.DisplayModeOption
import com.example.data.model.EngineConfig
import com.example.data.model.MainMenuItem
import com.example.data.model.SaveSlot
import com.example.data.model.TelemetrySnapshot
import com.example.data.model.TouchControlItem
import com.example.data.model.TouchPreset
import com.example.data.model.TouchPresetStoreState
import com.example.data.storage.ConfigRepository
import com.example.data.storage.SaveManagerRepository
import com.example.data.storage.TouchPresetRepository
import com.example.engine.GameSessionController
import com.example.engine.GameSessionState
import com.example.engine.Gta4Engine
import com.example.engine.JniEngineNative
import com.example.engine.EngineOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class LauncherUiState(
    val currentScreen: AppScreen = AppScreen.MAIN_MENU,
    val selectedMenuItem: MainMenuItem = MainMenuItem.CONTINUE_GAME,
    val savedConfig: EngineConfig = EngineConfig(),
    val draftConfig: EngineConfig = EngineConfig(),
    val configWarning: String? = null,
    val displayModes: List<DisplayModeOption> = emptyList(),
    val deviceInfo: DeviceInfo? = null,
    val saveSlots: List<SaveSlot> = emptyList(),
    val selectedSaveId: String? = null,
    val backups: List<BackupEntry> = emptyList(),
    val presetStore: TouchPresetStoreState = TouchPresetStoreState(),
    val draftControlSettings: ControlGlobalSettings = ControlGlobalSettings(),
    val editorPresetId: String? = null,
    val editorControls: List<TouchControlItem> = emptyList(),
    val editorSelectedControl: ControlId? = ControlId.MOVE_STICK,
    val editorGridSnap: Boolean = false,
    val editorDirty: Boolean = false,
    val auditLog: List<AuditEvent> = emptyList(),
    val diagnosticJson: String? = null,
    val gameContentStatus: String? = null,
    val showExitDialog: Boolean = false,
    val toastMessage: String? = null,
    val cacheBytesText: String = "0 KB",
) {
    val configDirty: Boolean
        get() = draftConfig != savedConfig

    val controlSettingsDirty: Boolean
        get() = draftControlSettings != presetStore.settings

    val selectedSave: SaveSlot?
        get() = saveSlots.firstOrNull { it.id == selectedSaveId } ?: saveSlots.firstOrNull()
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    private val configRepo = ConfigRepository(context.filesDir)
    private val presetRepo = TouchPresetRepository(context.filesDir)
    private val saveRepo = SaveManagerRepository(context.filesDir)
    /** Saves REALES del motor (save_gta4): solo lectura, formato XCONTENT_DATA. */
    private val motorSaveRepo = MotorSaveRepository(File(context.filesDir, "save_gta4"))

    /** GTA4_GAME_DIR: donde C-5 colocará el contenido de la instalación. */
    private val gameDir: File by lazy {
        File(context.getExternalFilesDir(null) ?: File(context.filesDir, "external"), "gta4")
    }
    private val gameContentValidator = GameContentValidator(gameDir)
    private val capabilities = DeviceCapabilities(context)
    val telemetry = RealTelemetryMonitor(context)

    /**
     * Motor LibertyDroid embebido (ABI v1). La carga real ocurre en [init] vía
     * [GameSessionController.prepare]: sin libgta4iv.so (etapa C-5) el gate de
     * arranque queda cerrado con el motivo explícito — nunca se finge arranque.
     */
    private val engine = Gta4Engine(JniEngineNative())
    val sessionController = GameSessionController(engine)

    /**
     * Captura del log del motor (tag logcat "gta4") durante la sesión. Se inicia
     * ANTES de cada arranque (la init de GPU —gpu:/vk-driver:— ocurre dentro de
     * start) y se detiene con volcado automático cuando la sesión termina o
     * falla: es la evidencia del diagnóstico de pantalla negra sin adb.
     */
    val engineLogCapture = EngineLogCapture()

    /** Gate REAL de arranque: solo cierto cuando la .so del motor fue dlopen'd. */
    val gameBootReady: StateFlow<Boolean> = sessionController.state
        .map { it is GameSessionState.Ready && it.bootable }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _uiState = MutableStateFlow(LauncherUiState())
    val uiState: StateFlow<LauncherUiState> = _uiState.asStateFlow()

    val telemetrySnapshot: StateFlow<TelemetrySnapshot> = telemetry.snapshot

    init {
        engine.auditSink = { event -> appendAudit("MOTOR", event.message, event.isError) }
        sessionController.auditSink = { event -> appendAudit("MOTOR", event.message, event.isError) }
        viewModelScope.launch(Dispatchers.IO) {
            sessionController.prepare()
        }
        // Detención + volcado automático del log capturado al terminar/fallar la
        // sesión (el archivo queda en files/diagnostico/, accesible con adb o desde
        // el propio launcher si el usuario lo comparte).
        viewModelScope.launch(Dispatchers.IO) {
            sessionController.state.collect { state ->
                if ((state is GameSessionState.Terminated || state is GameSessionState.Failed) &&
                    engineLogCapture.isRunning
                ) {
                    engineLogCapture.stop()
                    val dumped = dumpDiagnosticLog()
                    appendAudit(
                        "DIAGNÓSTICO",
                        if (dumped != null) {
                            "Log del motor capturado (${engineLogCapture.lineCount} líneas). " +
                                "Usa 'Copiar todo el log' en la pantalla Diagnóstico para enviarlo."
                        } else {
                            "Log del motor capturado (${engineLogCapture.lineCount} líneas), " +
                                "sin volcado interno. Usa 'Copiar todo el log' en Diagnóstico."
                        },
                        isError = dumped == null,
                    )
                }
            }
        }
        loadInitialState()
    }

    private fun loadInitialState() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfgLoad = configRepo.load()
            val presetLoad = presetRepo.load()
            val saves = listContinueSaves()
            val backups = saveRepo.listBackups()
            val displayModes = capabilities.querySupportedDisplayModes()
            val deviceInfo = capabilities.queryDeviceInfo()
            val cacheBytes = calculateDirSize(context.cacheDir)

            _uiState.update {
                it.copy(
                    savedConfig = cfgLoad.config,
                    draftConfig = cfgLoad.config,
                    configWarning = cfgLoad.warning,
                    displayModes = displayModes,
                    deviceInfo = deviceInfo,
                    saveSlots = saves,
                    selectedSaveId = saves.firstOrNull()?.id,
                    backups = backups,
                    presetStore = presetLoad,
                    draftControlSettings = presetLoad.settings,
                    cacheBytesText = formatBytes(cacheBytes),
                    auditLog = listOf(
                        AuditEvent(System.currentTimeMillis(), "SISTEMA", "Ajustes, controles y partidas listos."),
                    ),
                )
            }
        }
    }

    fun navigateTo(screen: AppScreen) {
        _uiState.update { state ->
            when (screen) {
                AppScreen.SETTINGS -> state.copy(currentScreen = screen, draftConfig = state.savedConfig)
                AppScreen.CONTROLS -> state.copy(currentScreen = screen, draftControlSettings = state.presetStore.settings)
                AppScreen.TOUCH_EDITOR -> {
                    val active = state.presetStore.activePreset
                    state.copy(
                        currentScreen = screen,
                        editorPresetId = active.id,
                        editorControls = active.controls,
                        editorSelectedControl = ControlId.MOVE_STICK,
                        editorDirty = false,
                    )
                }
                else -> state.copy(currentScreen = screen)
            }
        }
        if (screen == AppScreen.PERFORMANCE) {
            telemetry.forceRefresh()
            refreshCacheSize()
        } else if (screen == AppScreen.DATA_MANAGER || screen == AppScreen.CONTINUE_GAME) {
            refreshSavesAndBackups()
        } else if (screen == AppScreen.NEW_GAME) {
            // C-3b: inspección REAL de GTA4_GAME_DIR para el resumen en pantalla.
            viewModelScope.launch(Dispatchers.IO) {
                val summary = gameContentValidator.validate().summary()
                _uiState.update { it.copy(gameContentStatus = summary) }
            }
        }
    }

    fun activateMainMenuItem(item: MainMenuItem) {
        _uiState.update { it.copy(selectedMenuItem = item) }
        val target = item.screen
        if (target == null) {
            _uiState.update { it.copy(showExitDialog = true) }
        } else {
            navigateTo(target)
        }
    }

    fun navigateBack() {
        val current = _uiState.value.currentScreen
        when (current) {
            AppScreen.TOUCH_EDITOR -> _uiState.update { it.copy(currentScreen = AppScreen.CONTROLS) }
            AppScreen.MAIN_MENU -> _uiState.update { it.copy(showExitDialog = true) }
            else -> _uiState.update { it.copy(currentScreen = AppScreen.MAIN_MENU) }
        }
    }

    fun dismissExitDialog() = _uiState.update { it.copy(showExitDialog = false) }
    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    // ---- Settings ----
    fun updateDraftConfig(transform: (EngineConfig) -> EngineConfig) {
        _uiState.update { it.copy(draftConfig = transform(it.draftConfig)) }
    }

    fun applyConfig() {
        val draft = _uiState.value.draftConfig
        viewModelScope.launch(Dispatchers.IO) {
            configRepo.save(draft).onSuccess { saved ->
                // C-3c: con la sesión viva, los switches calientes se reescriben
                // junto al save dir; el motor los re-lee cada 1 s
                // (rexglue_glue/graphics.cpp:209-267). vk_driver NO se toca en
                // caliente (solo se lee al inicializar la GPU, vk_driver.cpp:12-13).
                var hotWrites = 0
                var hotFailure: String? = null
                val sessionActive = sessionController.state.value is GameSessionState.Active
                if (sessionActive) {
                    val switchesDir = File(context.filesDir, "save_gta4").parentFile
                    val writes = EngineOptions.build(saved).switches
                        .filter { it.hot }
                        .map { it.key to it.value }
                    val result = SwitchWriter(switchesDir).writeAll(writes)
                    hotWrites = writes.size
                    hotFailure = result.exceptionOrNull()?.message
                    appendAudit(
                        "MOTOR",
                        if (result.isSuccess) {
                            "Ajustes aplicados en caliente al motor ($hotWrites switches)."
                        } else {
                            "Fallo al aplicar switches en caliente: ${hotFailure ?: "sin detalle"}"
                        },
                        isError = result.isFailure,
                    )
                }
                _uiState.update {
                    it.copy(
                        savedConfig = saved,
                        draftConfig = saved,
                        configWarning = null,
                        toastMessage = when {
                            sessionActive && hotFailure == null ->
                                "Guardado y aplicado en caliente al motor ($hotWrites switches)."
                            sessionActive ->
                                "Guardado; el refresco en caliente falló (ver Registro)."
                            else ->
                                "Preferencias guardadas; se aplicarán al arrancar el juego."
                        },
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "Error: ${err.message}") }
            }
        }
    }

    fun resetConfigToDefault() {
        viewModelScope.launch(Dispatchers.IO) {
            configRepo.resetToDefault().onSuccess { saved ->
                appendAudit("CONFIG", "Valores predeterminados restaurados.")
                _uiState.update {
                    it.copy(
                        savedConfig = saved,
                        draftConfig = saved,
                        configWarning = null,
                        toastMessage = "Valores restablecidos.",
                    )
                }
            }
        }
    }

    // ---- Controls & Presets ----
    fun updateDraftControlSettings(transform: (ControlGlobalSettings) -> ControlGlobalSettings) {
        _uiState.update { it.copy(draftControlSettings = transform(it.draftControlSettings)) }
    }

    fun applyControlSettings() {
        val current = _uiState.value
        val updated = current.presetStore.copy(settings = current.draftControlSettings)
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.save(updated).onSuccess { saved ->
                appendAudit("CONTROLES", "Controles guardados (${saved.activePreset.name}).")
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        toastMessage = "Controles guardados; el overlay en juego los usa (canal setPad real).",
                    )
                }
            }
        }
    }

    fun resetControlsToDefault() {
        val resetState = _uiState.value.presetStore.copy(settings = ControlGlobalSettings())
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.restoreDefaultLayout(resetState).onSuccess { saved ->
                appendAudit("CONTROLES", "Distribución predeterminada restaurada.")
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        toastMessage = "Layout restablecido.",
                    )
                }
            }
        }
    }

    fun selectEditorPreset(presetId: String) {
        val target = _uiState.value.presetStore.presets.firstOrNull { it.id == presetId } ?: return
        val updatedStore = _uiState.value.presetStore.copy(
            settings = _uiState.value.presetStore.settings.copy(activePresetId = target.id),
        )
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.save(updatedStore).onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        editorPresetId = target.id,
                        editorControls = target.controls,
                        editorDirty = false,
                        toastMessage = "Preset: ${target.name}",
                    )
                }
            }
        }
    }

    fun selectEditorControl(controlId: ControlId) = _uiState.update { it.copy(editorSelectedControl = controlId) }
    fun toggleEditorGridSnap() = _uiState.update { it.copy(editorGridSnap = !it.editorGridSnap) }

    fun moveEditorControl(controlId: ControlId, normX: Float, normY: Float) {
        val snap = _uiState.value.editorGridSnap
        val finalX = if (snap) (Math.round(normX * 20f) / 20f) else normX
        val finalY = if (snap) (Math.round(normY * 20f) / 20f) else normY
        _uiState.update { state ->
            state.copy(
                editorControls = state.editorControls.map { item ->
                    if (item.id == controlId) item.copy(x = finalX, y = finalY).clamped() else item
                },
                editorSelectedControl = controlId,
                editorDirty = true,
            )
        }
    }

    fun updateSelectedControlStyle(scale: Float? = null, opacity: Float? = null, visible: Boolean? = null) {
        val selected = _uiState.value.editorSelectedControl ?: return
        _uiState.update { state ->
            state.copy(
                editorControls = state.editorControls.map { item ->
                    if (item.id == selected) {
                        item.copy(
                            scale = scale ?: item.scale,
                            opacity = opacity ?: item.opacity,
                            visible = visible ?: item.visible,
                        ).clamped()
                    } else item
                },
                editorDirty = true,
            )
        }
    }

    fun saveCurrentEditorPreset(refWidth: Int, refHeight: Int) {
        val state = _uiState.value
        val presetId = state.editorPresetId ?: state.presetStore.activePreset.id
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.updatePresetControls(state.presetStore, presetId, state.editorControls, refWidth, refHeight)
                .onSuccess { saved ->
                    appendAudit("PRESET", "Guardado '${saved.activePreset.name}'.")
                    _uiState.update {
                        it.copy(
                            presetStore = saved,
                            draftControlSettings = saved.settings,
                            editorDirty = false,
                            toastMessage = "Preset guardado.",
                        )
                    }
                }
        }
    }

    fun createNewPreset(name: String, refWidth: Int, refHeight: Int) {
        val state = _uiState.value
        val controls = state.editorControls.ifEmpty { state.presetStore.activePreset.controls }
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.createPreset(state.presetStore, name, controls, refWidth, refHeight).onSuccess { saved ->
                val created = saved.activePreset
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        editorPresetId = created.id,
                        editorControls = created.controls,
                        editorDirty = false,
                        toastMessage = "Creado '${created.name}'.",
                    )
                }
            }
        }
    }

    fun duplicatePreset(sourceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.duplicatePreset(_uiState.value.presetStore, sourceId).onSuccess { saved ->
                val created = saved.activePreset
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        editorPresetId = created.id,
                        editorControls = created.controls,
                        editorDirty = false,
                        toastMessage = "Duplicado '${created.name}'.",
                    )
                }
            }
        }
    }

    fun renamePreset(presetId: String, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.renamePreset(_uiState.value.presetStore, presetId, newName).onSuccess { saved ->
                _uiState.update { it.copy(presetStore = saved, toastMessage = "Nombre actualizado.") }
            }
        }
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.deletePreset(_uiState.value.presetStore, presetId).onSuccess { saved ->
                val active = saved.activePreset
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        editorPresetId = active.id,
                        editorControls = active.controls,
                        editorDirty = false,
                        toastMessage = "Preset eliminado.",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "No se pudo eliminar") }
            }
        }
    }

    fun restoreDefaultEditorLayout() {
        val defaultControls = TouchPreset.createDefault().controls
        viewModelScope.launch(Dispatchers.IO) {
            presetRepo.restoreDefaultLayout(_uiState.value.presetStore).onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        presetStore = saved,
                        draftControlSettings = saved.settings,
                        editorPresetId = saved.activePreset.id,
                        editorControls = defaultControls,
                        editorDirty = false,
                        toastMessage = "Layout predeterminado restaurado.",
                    )
                }
            }
        }
    }

    // ---- Saves & Backups ----
    fun selectSave(slotId: String) = _uiState.update { it.copy(selectedSaveId = slotId) }

    /**
     * Ranuras para «Continuar Partida»: las del launcher (JSON privado) más las
     * REALES del motor leídas de save_gta4 (R12), con origen marcado y sin
     * inventar campos que el formato no trae.
     */
    private fun listContinueSaves(): List<SaveSlot> =
        saveRepo.listSaves() + motorSaveRepo.list().map { record ->
            with(MotorSaveRepository.Companion) { record.toLauncherSlot() }
        }

    fun refreshSavesAndBackups() {
        viewModelScope.launch(Dispatchers.IO) {
            val saves = listContinueSaves()
            val backups = saveRepo.listBackups()
            _uiState.update {
                it.copy(
                    saveSlots = saves,
                    selectedSaveId = saves.firstOrNull { s -> s.id == it.selectedSaveId }?.id ?: saves.firstOrNull()?.id,
                    backups = backups,
                )
            }
        }
    }

    fun createNewCampaignSave() {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.createSaveSlot(
                title = "Historia Principal",
                chapter = "Prólogo",
                location = "Liberty City",
                progressPercent = 0f,
                source = "Nueva partida",
                thumbnailVariant = 0,
            ).onSuccess { slot ->
                val saves = listContinueSaves()
                appendAudit("PARTIDAS", "Nueva partida guardada: ${slot.fileName}")

                // C-3b: arranque real solo con contenido del juego Y gate abierto.
                val content = gameContentValidator.validate()
                _uiState.update { it.copy(gameContentStatus = content.summary()) }
                if (content.hasContent) {
                    sessionController.prepare()
                }
                if (!content.hasContent || !sessionController.canBoot) {
                    val reason = buildString {
                        if (!content.hasContent) {
                            append("El contenido del juego no está en ${gameDir.path}. ")
                        }
                        if (!sessionController.canBoot) {
                            when (val s = sessionController.state.value) {
                                is GameSessionState.Ready ->
                                    append(s.blockedReason ?: "El motor no está empaquetado (C-5).")
                                is GameSessionState.Blocked -> append(s.reason)
                                is GameSessionState.Failed -> append(s.reason)
                                else -> append("El motor no está disponible en este build (etapa C-5).")
                            }
                        }
                    }
                    _uiState.update {
                        it.copy(
                            saveSlots = saves,
                            selectedSaveId = slot.id,
                            currentScreen = AppScreen.CONTINUE_GAME,
                            toastMessage = "Ranura local creada. $reason",
                        )
                    }
                    return@onSuccess
                }
                _uiState.update {
                    it.copy(saveSlots = saves, selectedSaveId = slot.id)
                }
                engineLogCapture.start()
                sessionController.launch(gameDir, File(context.filesDir, "save_gta4").apply { mkdirs() }, _uiState.value.savedConfig)
                when (val after = sessionController.state.value) {
                    is GameSessionState.Active ->
                        _uiState.update { it.copy(currentScreen = AppScreen.GAME) }
                    is GameSessionState.Failed ->
                        _uiState.update { it.copy(currentScreen = AppScreen.CONTINUE_GAME, toastMessage = after.reason) }
                    else -> Unit
                }
            }
        }
    }

    fun createSnapshotSave() {
        val nextIdx = _uiState.value.saveSlots.size + 1
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.createSaveSlot(
                title = "Historia Principal #$nextIdx",
                chapter = "Liberty City",
                location = "Broker",
                progressPercent = 0f,
                source = "Guardado manual",
                thumbnailVariant = nextIdx % 2,
            ).onSuccess { slot ->
                appendAudit("PARTIDAS", "Guardado: ${slot.fileName}")
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Ranura local guardada; no es un guardado del juego.") }
            }
        }
    }

    fun loadSelectedSave(slot: SaveSlot) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.verifyAndLoad(slot).onSuccess { verified ->
                appendAudit("PARTIDAS", "Verificada: ${verified.title}")
                _uiState.update {
                    it.copy(selectedSaveId = verified.id, toastMessage = "Partida verificada: ${verified.title}")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Error al cargar") }
            }
        }
    }

    /**
     * Arranque real de campaña con la ranura verificada (C-2/C-3). Solo actúa
     * cuando el gate [gameBootReady] está abierto (librería del motor cargada);
     * en cualquier otro caso muestra el motivo exacto — sin arranque fingido.
     * La validación en dispositivo queda PENDIENTE DE VALIDACIÓN (C-5).
     */
    fun bootSelectedSave(slot: SaveSlot) {
        viewModelScope.launch(Dispatchers.IO) {
            if (slot.source != MotorSaveRepository.SOURCE_TAG) {
                val outcome = saveRepo.verifyAndLoad(slot)
                val verified = outcome.getOrNull()
                if (verified == null) {
                    _uiState.update {
                        it.copy(toastMessage = outcome.exceptionOrNull()?.message ?: "Error al cargar")
                    }
                    return@launch
                }
                appendAudit("PARTIDAS", "Verificada para arranque: ${verified.title}")
                _uiState.update { it.copy(selectedSaveId = verified.id) }
            } else {
                // Save real del motor: ya está en su formato nativo; el arranque
                // usa GTA4_SAVE_DIR tal cual (el juego enumera los saves al inicio).
                appendAudit("PARTIDAS", "Save real del motor seleccionado: ${slot.fileName}")
            }
            val before = sessionController.state.value
            if (before is GameSessionState.Terminated ||
                before is GameSessionState.Failed ||
                before is GameSessionState.Blocked
            ) {
                sessionController.prepare()
            }
            if (!sessionController.canBoot) {
                val reason = when (val s = sessionController.state.value) {
                    is GameSessionState.Ready ->
                        s.blockedReason ?: "El motor no está disponible en este build (etapa C-5)."
                    is GameSessionState.Blocked -> s.reason
                    is GameSessionState.Failed -> s.reason
                    else -> "El motor no está disponible en este build (etapa C-5)."
                }
                _uiState.update { it.copy(toastMessage = reason) }
                return@launch
            }
            // GTA4_SAVE_DIR del launcher (padre = directorio de switches calientes)
            // y GTA4_GAME_DIR con los materiales del juego (C-5 los puebla).
            val saveDir = File(context.filesDir, "save_gta4").apply { mkdirs() }
            engineLogCapture.start()
            sessionController.launch(gameDir, saveDir, _uiState.value.savedConfig)
            when (val after = sessionController.state.value) {
                is GameSessionState.Active ->
                    _uiState.update { it.copy(currentScreen = AppScreen.GAME) }
                is GameSessionState.Failed ->
                    _uiState.update { it.copy(toastMessage = after.reason) }
                else -> Unit
            }
        }
    }

    /**
     * Canal real de entrada del juego (C-1/C-3e): el overlay emite el estado
     * exacto del contrato `nativeSetPad` (botones u16, triggers 0..255, sticks
     * i16 con Y arriba). Sin motor cargado, la fachada no-op ya es honesta.
     */
    fun setGamePad(pad: com.example.ui.overlay.PadState) {
        engine.setPad(
            buttons = pad.buttons,
            leftTrigger = pad.leftTrigger,
            rightTrigger = pad.rightTrigger,
            thumbLx = pad.thumbLx,
            thumbLy = pad.thumbLy,
            thumbRx = pad.thumbRx,
            thumbRy = pad.thumbRy,
        )
    }

    fun backupSlot(slot: SaveSlot) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.backupSlot(slot).onSuccess { entry ->
                appendAudit("COPIAS", "Copia creada: ${entry.fileName}")
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Copia creada.") }
            }
        }
    }

    fun restoreBackup(backup: BackupEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.restoreBackup(backup).onSuccess {
                appendAudit("COPIAS", "Copia restaurada: ${backup.fileName}")
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Copia restaurada.") }
            }
        }
    }

    fun deleteSlot(slot: SaveSlot) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.deleteSlot(slot).onSuccess {
                appendAudit("PARTIDAS", "Eliminada: ${slot.fileName}")
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Partida eliminada.") }
            }
        }
    }

    fun deleteBackup(backup: BackupEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.deleteBackup(backup).onSuccess {
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Copia eliminada.") }
            }
        }
    }

    fun importSaveJson(rawJson: String, label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.importSaveJson(rawJson, label).onSuccess { slot ->
                appendAudit("IMPORTAR", "Importada: ${slot.fileName}")
                refreshSavesAndBackups()
                _uiState.update { it.copy(toastMessage = "Partida importada.") }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "Error: ${err.message}") }
            }
        }
    }

    fun exportSelectedSaveJson(): String? =
        _uiState.value.selectedSave?.let { saveRepo.exportSaveJson(it).getOrNull() }

    // ---- Performance Diagnostics & Cache ----
    fun generateDiagnosticReport() {
        viewModelScope.launch(Dispatchers.IO) {
            val info = capabilities.queryDeviceInfo()
            val modes = capabilities.querySupportedDisplayModes()
            val json = capabilities.buildDiagnosticJson(info, modes)
            _uiState.update { it.copy(deviceInfo = info, displayModes = modes, diagnosticJson = json) }
        }
    }

    fun dismissDiagnosticModal() = _uiState.update { it.copy(diagnosticJson = null) }

    fun copyDiagnosticToClipboard() {
        val text = _uiState.value.diagnosticJson ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Diagnostico", text))
        _uiState.update { it.copy(toastMessage = "Copiado al portapapeles.") }
    }

    fun clearAppCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val before = calculateDirSize(context.cacheDir)
            context.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
            val after = calculateDirSize(context.cacheDir)
            val freed = (before - after).coerceAtLeast(0L)
            _uiState.update {
                it.copy(
                    cacheBytesText = formatBytes(after),
                    toastMessage = "Caché limpiada (${formatBytes(freed)}).",
                )
            }
        }
    }

    private fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(cacheBytesText = formatBytes(calculateDirSize(context.cacheDir))) }
        }
    }

    private fun appendAudit(category: String, message: String, isError: Boolean = false) {
        val entry = AuditEvent(System.currentTimeMillis(), category, message, isError)
        _uiState.update { it.copy(auditLog = (listOf(entry) + it.auditLog).take(30)) }
    }

    /** Snapshot del log del motor para la pantalla de diagnóstico. */
    fun engineLogSnapshot(): List<String> = engineLogCapture.snapshot()

    /**
     * Vuelca el log capturado a files/diagnostico/gta4_diagnostico_<marca> .txt
     * con una cabecera de contexto real (dispositivo, config Vulkan, estado de
     * sesión). Respaldo interno en caso de que el proceso muera antes de que el
     * usuario copie el log; la entrega al usuario es por portapapeles.
     * Devuelve el archivo o null si la escritura falló.
     */
    private fun dumpDiagnosticLog(): File? {
        val dir = File(context.filesDir, "diagnostico")
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        val header = buildList {
            add("GTA IV Android — log de diagnóstico del motor")
            add("Generado: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
            add("Dispositivo: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} — Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            add("SOC: ${if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else "—"}")
            add("Vulkan seleccionado en Ajustes: ${_uiState.value.savedConfig.vulkanBackend.label}")
            add("Sesión: ${sessionController.state.value.javaClass.simpleName}")
            add("Líneas capturadas: ${engineLogCapture.lineCount}")
        }
        return engineLogCapture.dumpTo(File(dir, "gta4_diagnostico_$stamp.txt"), header)
            .onFailure { appendAudit("DIAGNÓSTICO", "No se pudo guardar el log: ${it.message ?: "sin detalle"}", isError = true) }
            .getOrNull()
    }

    private fun calculateDirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024f * 1024f))
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024f)
        else -> "$bytes B"
    }

    override fun onCleared() {
        telemetry.stop()
        super.onCleared()
    }
}
