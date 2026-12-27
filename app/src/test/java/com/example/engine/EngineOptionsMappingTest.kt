package com.example.engine

import com.example.data.engine.SwitchWriter
import com.example.data.model.EngineConfig
import com.example.data.model.FpsLimitOption
import com.example.data.model.QualityLevel
import com.example.data.model.VulkanBackendOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mapeo EngineConfig → claves reales del motor. Cada aserción cita la clave del
 * motor correspondiente; lo que el motor no tiene (texturas) debe aparecer como
 * no soportado, nunca como clave inventada.
 */
class EngineOptionsMappingTest {

    @Test
    fun automaticDegradationIsAlwaysZero() {
        // §7 de la especificación: sin degradación automática por defecto.
        val mapping = EngineOptions.build(EngineConfig())
        val switches = mapping.switches.associate { it.key to it.value }
        assertEquals("0", switches["draw_distance_auto"])
        assertEquals("0", switches["thermal_ceiling"])
        assertEquals("0", switches["fps_guard"])
    }

    @Test
    fun frameLimitUsesOnlyNativeValues() {
        val mapping = EngineOptions.build(EngineConfig(fpsLimit = FpsLimitOption.FPS_60))
        val switches = mapping.switches.associate { it.key to it.value }
        assertEquals("60", switches["frame_limit"])

        val all = FpsLimitOption.entries.map { it.value }
        assertEquals(EngineOptions.NATIVE_FRAME_LIMITS, all.toSet())
        assertFalse(45 in all)
    }

    @Test
    fun qualityMapsToRealResolutionQualityValues() {
        val low = EngineOptions.build(EngineConfig(renderQuality = QualityLevel.LOW))
        assertEquals("rendimiento", low.switches.first { it.key == "quality" }.value)
        val medium = EngineOptions.build(EngineConfig(renderQuality = QualityLevel.MEDIUM))
        assertEquals("equilibrada", medium.switches.first { it.key == "quality" }.value)
        val high = EngineOptions.build(EngineConfig(renderQuality = QualityLevel.HIGH))
        assertEquals("alta", high.switches.first { it.key == "quality" }.value)
        val ultra = EngineOptions.build(EngineConfig(renderQuality = QualityLevel.ULTRA))
        assertEquals("nativa", ultra.switches.first { it.key == "quality" }.value)
    }

    @Test
    fun shadowsLowDisablesShadowInterval() {
        val low = EngineOptions.build(EngineConfig(shadows = QualityLevel.LOW))
        assertEquals("0", low.switches.first { it.key == "shadows" }.value)
        val ultra = EngineOptions.build(EngineConfig(shadows = QualityLevel.ULTRA))
        assertEquals("1", ultra.switches.first { it.key == "shadows" }.value)
    }

    @Test
    fun vulkanBackendWritesStartupOnlyVkDriver() {
        val stock = EngineOptions.build(EngineConfig(vulkanBackend = VulkanBackendOption.STOCK_ADRENO))
        val stockWrite = stock.switches.first { it.key == "vk_driver" }
        assertEquals("system", stockWrite.value)
        assertFalse(stockWrite.hot)

        val turnip = EngineOptions.build(EngineConfig(vulkanBackend = VulkanBackendOption.TURNIP))
        assertEquals("turnip", turnip.switches.first { it.key == "vk_driver" }.value)

        val auto = EngineOptions.build(EngineConfig(vulkanBackend = VulkanBackendOption.AUTO))
        assertTrue(auto.switches.none { it.key == "vk_driver" })
    }

    @Test
    fun disabledVulkanAndTexturesAreReportedUnsupportedNotFaked() {
        val disabled = EngineOptions.build(EngineConfig(vulkanBackend = VulkanBackendOption.DISABLED))
        assertTrue(disabled.unsupported.any { it.startsWith("vulkanBackend=disabled") })
        assertTrue(disabled.switches.none { it.key == "vk_driver" })

        val any = EngineOptions.build(EngineConfig())
        assertTrue(any.unsupported.any { it.startsWith("textures:") })
        assertTrue(any.switches.none { it.key == "textures" })
    }

    @Test
    fun everyHotSwitchIsAcceptableByTheBridgeAndTheSwitchWriter() {
        val mapping = EngineOptions.build(EngineConfig())
        for (write in mapping.switches) {
            val bridgeWillAccept = if (write.hot) {
                SwitchWriter.HOT_SWITCHES.contains(write.key)
            } else {
                SwitchWriter.STARTUP_SWITCHES.contains(write.key)
            }
            assertTrue("switch ${write.key} debe existir en el motor", bridgeWillAccept)
            assertEquals(
                "valor de ${write.key} debe pasar la validación del motor",
                null,
                SwitchWriter.validate(write.key, write.value),
            )
        }
    }

    @Test
    fun drawDistanceFogAndDensityEmitRealCvarValues() {
        val mapping = EngineOptions.build(
            EngineConfig(drawDistance = QualityLevel.ULTRA, visualEffects = QualityLevel.LOW),
        )
        val switches = mapping.switches.associate { it.key to it.value }
        assertEquals("1", switches["draw_distance"])
        assertEquals("0", switches["fog"]) // 0 = los 1500 m del juego
        assertEquals("0.6", switches["density"])
    }
}
