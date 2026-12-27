package com.example

import com.example.data.model.ControlId
import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.QualityLevel
import com.example.data.model.SaveIntegrity
import com.example.data.model.TouchPreset
import com.example.data.model.TouchPresetStoreState
import com.example.data.model.VulkanBackendOption
import com.example.data.storage.ConfigRepository
import com.example.data.storage.SaveManagerRepository
import com.example.data.storage.TouchPresetRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistenceRepositoriesTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun configPersistsAndRecoversFromBackupOnCorruption() {
        val repo = ConfigRepository(tempDir.root)
        val first = EngineConfig(
            borderlessFullscreen = false,
            fpsLimit = FpsLimitOption.FPS_40,
            shadows = QualityLevel.MEDIUM,
            vulkanBackend = VulkanBackendOption.STOCK_ADRENO,
        )
        assertTrue(repo.save(first).isSuccess)
        // Second save rotates first into .bak
        val second = first.copy(borderlessFullscreen = true, fpsLimit = FpsLimitOption.FPS_30)
        assertTrue(repo.save(second).isSuccess)

        val reloaded = repo.load()
        assertEquals(true, reloaded.config.borderlessFullscreen)
        assertEquals(FpsLimitOption.FPS_30, reloaded.config.fpsLimit)
        assertEquals(QualityLevel.MEDIUM, reloaded.config.shadows)
        assertEquals(VulkanBackendOption.STOCK_ADRENO, reloaded.config.vulkanBackend)

        // Corrupt primary file -> must recover from .bak with warning
        File(tempDir.root, "engine_config.json").writeText("{corrupt json")
        val recovered = repo.load()
        assertNotNull(recovered.warning)
        assertEquals(FpsLimitOption.FPS_40, recovered.config.fpsLimit)
    }

    @Test
    fun legacy45FpsConfigFallsBackToNativeLimit() {
        // Un 45 guardado por builds anteriores no es nativo del motor
        // (gta4_frame_limiter.h:10-13); fromValue lo mapea a 60.
        assertEquals(FpsLimitOption.FPS_60, FpsLimitOption.fromValue(45))
        assertEquals(FpsLimitOption.FPS_120, FpsLimitOption.fromValue(120))
    }

    @Test
    fun touchPresetsFullCrudClampingAndPersistence() {
        val repo = TouchPresetRepository(tempDir.root)
        val initial = repo.load()
        assertEquals(1, initial.presets.size)

        // Move 3 controls including an out-of-bounds value to verify clamping
        val moved = initial.activePreset.controls.map { item ->
            when (item.id) {
                ControlId.FIRE -> item.copy(x = 0.65f, y = 0.32f, scale = 1.4f, opacity = 0.7f)
                ControlId.JUMP -> item.copy(x = 1.50f, y = -0.20f) // must clamp
                ControlId.MOVE_STICK -> item.copy(x = 0.22f, y = 0.55f)
                else -> item
            }
        }

        val createdState = repo.createPreset(initial, "Garra 4 Dedos", moved, 2400, 1080).getOrThrow()
        assertEquals(2, createdState.presets.size)
        val created = createdState.activePreset
        assertEquals("Garra 4 Dedos", created.name)

        // Re-instantiate repository simulating full app restart
        val afterRestart = TouchPresetRepository(tempDir.root).load()
        assertEquals(created.id, afterRestart.settings.activePresetId)
        val fire = afterRestart.activePreset.controls.first { it.id == ControlId.FIRE }
        assertEquals(0.65f, fire.x, 0.001f)
        assertEquals(0.32f, fire.y, 0.001f)
        assertEquals(1.4f, fire.scale, 0.001f)

        val jump = afterRestart.activePreset.controls.first { it.id == ControlId.JUMP }
        assertTrue(jump.x <= 0.95f)
        assertTrue(jump.y >= 0.05f)

        // Duplicate, rename, switch, delete
        val duplicated = repo.duplicatePreset(afterRestart, created.id).getOrThrow()
        assertEquals(3, duplicated.presets.size)
        val renamed = repo.renamePreset(duplicated, duplicated.activePreset.id, "Personalizado B").getOrThrow()
        assertEquals("Personalizado B", renamed.activePreset.name)

        val deleted = repo.deletePreset(renamed, created.id).getOrThrow()
        assertEquals(2, deleted.presets.size)

        // Cannot delete built-in preset
        assertTrue(repo.deletePreset(deleted, TouchPreset.DEFAULT_PRESET_ID).isFailure)

        // Restore default preserves user preset and sets default active
        val restored = repo.restoreDefaultLayout(deleted).getOrThrow()
        assertEquals(TouchPreset.DEFAULT_PRESET_ID, restored.settings.activePresetId)
        assertEquals(2, restored.presets.size)
    }

    @Test
    fun corruptPresetFileTriggersWarningWithoutSilentOverwrite() {
        val repo = TouchPresetRepository(tempDir.root)
        File(tempDir.root, "touch_presets.json").writeText("NOT_VALID_JSON")
        val loaded = repo.load()
        assertNotNull(loaded.corruptionWarning)
        assertEquals("NOT_VALID_JSON", File(tempDir.root, "touch_presets.json").readText())
    }

    @Test
    fun saveManagerRoundTripBackupRestoreAndCorruptionDetection() {
        val repo = SaveManagerRepository(tempDir.root)
        assertTrue(repo.listSaves().isEmpty())

        val slot = repo.createSaveSlot(
            title = "Historia Principal",
            chapter = "Prólogo",
            location = "Broker · Liberty City",
            progressPercent = 12.5f,
        ).getOrThrow()
        assertEquals(SaveIntegrity.VALID, slot.integrity)

        val verified = repo.verifyAndLoad(slot).getOrThrow()
        assertEquals(slot.sha256, verified.sha256)

        val backup = repo.backupSlot(slot).getOrThrow()
        assertEquals(SaveIntegrity.VALID, backup.integrity)

        // Delete original and restore from backup
        assertTrue(repo.deleteSlot(slot).isSuccess)
        assertTrue(repo.listSaves().isEmpty())

        val restored = repo.restoreBackup(backup).getOrThrow()
        assertEquals(slot.id, restored.id)
        assertEquals(SaveIntegrity.VALID, restored.integrity)

        // Tamper JSON payload hash -> verify must fail
        val tamperedFile = File(repo.savesDir, restored.fileName)
        tamperedFile.writeText(tamperedFile.readText().replace("Broker", "Alterado"))
        val tamperedList = repo.listSaves()
        assertFalse(tamperedList.first().integrity == SaveIntegrity.VALID)
        assertTrue(repo.verifyAndLoad(tamperedList.first()).isFailure)
    }

    @Test
    fun adaptToViewportPreservesSafeMarginsAcrossAspectRatios() {
        val preset = TouchPreset.createDefault()
        val tabletAdapted = preset.adaptToViewport(1600f, 1200f) // 4:3
        tabletAdapted.forEach { item ->
            assertTrue("x out of bounds for ${item.id}: ${item.x}", item.x in 0.05f..0.95f)
            assertTrue("y out of bounds for ${item.id}: ${item.y}", item.y in 0.05f..0.95f)
        }
        val ultrawideAdapted = preset.adaptToViewport(2520f, 1080f) // 21:9
        ultrawideAdapted.forEach { item ->
            assertTrue("x out of bounds for ${item.id}: ${item.x}", item.x in 0.05f..0.95f)
            assertTrue("y out of bounds for ${item.id}: ${item.y}", item.y in 0.05f..0.95f)
        }
    }
}
