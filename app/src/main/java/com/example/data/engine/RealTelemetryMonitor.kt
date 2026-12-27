package com.example.data.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import com.example.data.model.FrameSample
import com.example.data.model.MetricReading
import com.example.data.model.TelemetrySnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Real device telemetry monitor. Every numeric figure comes exclusively from
 * real Android APIs:
 * - Launcher UI FPS / p50 / p95 / p99 frame intervals: Choreographer.FrameCallback timestamps
 * - Process CPU %: delta of Process.getElapsedCpuTime() / wall elapsed * CPU cores
 * - System RAM: ActivityManager.MemoryInfo
 * - App native heap: Debug.getNativeHeapAllocatedSize()
 * - Battery temp (°C): ACTION_BATTERY_CHANGED EXTRA_TEMPERATURE
 * - Thermal status: PowerManager.getCurrentThermalStatus() (API 29+)
 * - GPU busy %: explicitly marked "No disponible" (not exposed to non-root apps)
 */
class RealTelemetryMonitor(private val context: Context) {

    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    private var running = false
    private var lastFrameNanos = 0L
    private var lastPublishMs = 0L
    private var lastCpuTimeMs = 0L
    private var lastWallTimeMs = 0L
    private val frameTimesWindow = ArrayDeque<Float>(120)
    private val chartSamples = ArrayDeque<FrameSample>(90)
    private val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastFrameNanos != 0L) {
                val deltaMs = (frameTimeNanos - lastFrameNanos) / 1_000_000f
                if (deltaMs in 1f..500f) {
                    if (frameTimesWindow.size >= 120) frameTimesWindow.removeFirst()
                    frameTimesWindow.addLast(deltaMs)
                }
            }
            lastFrameNanos = frameTimeNanos

            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastPublishMs >= 500L) {
                publish(nowMs)
                lastPublishMs = nowMs
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        lastPublishMs = SystemClock.elapsedRealtime()
        lastCpuTimeMs = Process.getElapsedCpuTime()
        lastWallTimeMs = SystemClock.elapsedRealtime()
        publish(lastWallTimeMs)
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    fun forceRefresh() {
        publish(SystemClock.elapsedRealtime())
    }

    private fun publish(nowElapsedMs: Long) {
        val nowWall = System.currentTimeMillis()
        val sortedFrames = frameTimesWindow.toList().sorted()
        val avgMs = if (sortedFrames.isNotEmpty()) sortedFrames.average().toFloat() else 0f
        val fps = if (avgMs > 0f) (1000f / avgMs).coerceIn(0f, 240f) else 0f
        val p50 = percentile(sortedFrames, 0.50f)
        val p95 = percentile(sortedFrames, 0.95f)
        val p99 = percentile(sortedFrames, 0.99f)

        if (fps > 0f) {
            if (chartSamples.size >= 90) chartSamples.removeFirst()
            chartSamples.addLast(FrameSample(nowWall, fps, avgMs))
        }

        val cpuNow = Process.getElapsedCpuTime()
        val wallDelta = (nowElapsedMs - lastWallTimeMs).coerceAtLeast(1L)
        val cpuDelta = (cpuNow - lastCpuTimeMs).coerceAtLeast(0L)
        val cpuReading = if (lastWallTimeMs > 0L && nowElapsedMs > lastWallTimeMs) {
            val pct = ((cpuDelta.toFloat() / wallDelta.toFloat()) / coreCount.toFloat() * 100f)
                .coerceIn(0f, 100f)
            MetricReading(
                valueText = "${pct.roundToInt()}%",
                available = true,
                source = "Process.getElapsedCpuTime() ($coreCount núcleos)",
                note = "Uso del proceso launcher",
            )
        } else {
            MetricReading("Midiendo…", false, "Process.getElapsedCpuTime()")
        }
        lastCpuTimeMs = cpuNow
        lastWallTimeMs = nowElapsedMs

        val ramReading = readRam()
        val heapMb = Debug.getNativeHeapAllocatedSize() / (1024f * 1024f)
        val batteryTemp = readBatteryTemp()
        val thermal = readThermalStatus()

        _snapshot.value = TelemetrySnapshot(
            timestampMs = nowWall,
            currentFps = fps,
            fpsText = if (fps > 0f) "${fps.roundToInt()}" else "—",
            p50Ms = p50,
            p95Ms = p95,
            p99Ms = p99,
            cpu = cpuReading,
            gpu = MetricReading(
                valueText = "No disponible",
                available = false,
                source = "Android SDK (sin root)",
                note = "GPU % no expuesta al espacio de usuario; usar Perfetto/AGI o Snapdragon Profiler",
            ),
            ram = ramReading,
            appHeapMb = heapMb,
            batteryTemp = batteryTemp,
            thermalStatus = thermal,
            samples = chartSamples.toList(),
        )
    }

    private fun readRam(): MetricReading {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return MetricReading("No disponible", false, "ActivityManager")
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val usedGb = (info.totalMem - info.availMem) / (1024f * 1024f * 1024f)
        val totalGb = info.totalMem / (1024f * 1024f * 1024f)
        return MetricReading(
            valueText = "%.1f / %.1f GB".format(usedGb, totalGb),
            available = true,
            source = "ActivityManager.MemoryInfo",
            note = if (info.lowMemory) "Memoria baja detectada" else "RAM global del sistema",
        )
    }

    private fun readBatteryTemp(): MetricReading {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return MetricReading("No disponible", false, "ACTION_BATTERY_CHANGED")
        val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (tenths == Int.MIN_VALUE) {
            return MetricReading("No disponible", false, "ACTION_BATTERY_CHANGED")
        }
        val celsius = tenths / 10f
        return MetricReading(
            valueText = "%.1f°C".format(celsius),
            available = true,
            source = "Sensor de batería",
            note = "Temperatura de batería (no temperatura del SoC)",
        )
    }

    private fun readThermalStatus(): MetricReading {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return MetricReading("No disponible", false, "PowerManager (< API 29)")
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return MetricReading("No disponible", false, "PowerManager")
        val label = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Tibia (Light)"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderada"
            PowerManager.THERMAL_STATUS_SEVERE -> "Alta (Severe)"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Crítica"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergencia"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Apagado"
            else -> "Desconocido"
        }
        return MetricReading(
            valueText = label,
            available = true,
            source = "PowerManager.currentThermalStatus",
            note = "API ${Build.VERSION.SDK_INT}",
        )
    }

    private fun percentile(sorted: List<Float>, p: Float): Float {
        if (sorted.isEmpty()) return 0f
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}
