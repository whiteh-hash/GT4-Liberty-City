package com.example.data.engine

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.example.data.model.DisplayModeOption
import org.json.JSONArray
import org.json.JSONObject
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface
import javax.microedition.khronos.opengles.GL10

data class DeviceInfo(
    val vulkanSupported: Boolean,
    val vulkanVersion: String,
    val gpuRenderer: String,
    val socInfo: String,
)

class DeviceCapabilities(private val context: Context) {

    fun queryDeviceInfo(): DeviceInfo {
        val pm = context.packageManager
        val vulkanSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 0)
        val vulkanVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            pm.systemAvailableFeatures
                .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                ?.version
                ?.let { v -> "${(v ushr 22) and 0x7F}.${(v ushr 12) and 0x3FF}.${v and 0xFFF}" }
                ?: "No reportada"
        } else {
            "No disponible"
        }
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { !it.isNullOrBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE
        } else {
            Build.HARDWARE
        }
        return DeviceInfo(
            vulkanSupported = vulkanSupported,
            vulkanVersion = vulkanVersion,
            gpuRenderer = probeGpuRenderer(),
            socInfo = soc,
        )
    }

    fun querySupportedDisplayModes(): List<DisplayModeOption> {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()
        val currentMode = display.mode
        return display.supportedModes
            .sortedWith(compareByDescending<Display.Mode> { it.physicalWidth * it.physicalHeight }.thenByDescending { it.refreshRate })
            .map { mode ->
                DisplayModeOption(
                    modeId = mode.modeId,
                    width = mode.physicalWidth,
                    height = mode.physicalHeight,
                    refreshRate = mode.refreshRate,
                    label = "${mode.physicalWidth}×${mode.physicalHeight} · ${"%.0f".format(mode.refreshRate)} Hz",
                    isCurrent = mode.modeId == currentMode.modeId,
                )
            }
    }

    fun buildDiagnosticJson(info: DeviceInfo, modes: List<DisplayModeOption>): String = JSONObject().apply {
        put("modelo", "${Build.MANUFACTURER} ${Build.MODEL}")
        put("android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        put("soc", info.socInfo)
        put("gpu", info.gpuRenderer)
        put("vulkanDisponible", info.vulkanSupported)
        put("vulkanVersion", info.vulkanVersion)
        put("modosPantalla", JSONArray().apply {
            modes.forEach { put("${it.width}x${it.height}@${"%.0f".format(it.refreshRate)}Hz") }
        })
    }.toString(2)

    private fun probeGpuRenderer(): String = runCatching {
        val egl = EGLContext.getEGL() as EGL10
        val display: EGLDisplay = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
        if (display == EGL10.EGL_NO_DISPLAY) return "No disponible"
        val version = IntArray(2)
        if (!egl.eglInitialize(display, version)) return "No disponible"
        val attribs = intArrayOf(
            EGL10.EGL_RENDERABLE_TYPE, 4,
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
            EGL10.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, configs, 1, num) || configs[0] == null) {
            egl.eglTerminate(display)
            return "No disponible"
        }
        val ctx = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, intArrayOf(0x3098, 2, EGL10.EGL_NONE))
        val surface: EGLSurface = egl.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE))
        egl.eglMakeCurrent(display, surface, surface, ctx)
        val renderer = (ctx.gl as GL10).glGetString(GL10.GL_RENDERER) ?: "No disponible"
        egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
        egl.eglDestroySurface(display, surface)
        egl.eglDestroyContext(display, ctx)
        egl.eglTerminate(display)
        renderer
    }.getOrElse { "No disponible" }
}
