package com.example.engine

import java.nio.ByteBuffer

/**
 * Superficie nativa del bridge ABI v1. La fachada ([Gta4Engine]) habla con esta
 * interfaz; la única implementación en dispositivo es [JniEngineNative], cuyas
 * funciones `external` se registran con RegisterNatives en JNI_OnLoad de
 * libgta4bridge.so (bridge/gta4_bridge_jni.cpp) con los MISMOS nombres de método,
 * de modo que un desajuste de firma rompe la carga de la librería (JNI_ERR) en
 * lugar de fallar más tarde en pleno juego. Las pruebas de contrato inyectan un
 * sustituto de esta interfaz: eso prueba la LÓGICA de la fachada, no el bridge
 * nativo (ese se prueba en host con librería de prueba y en dispositivo queda
 * PENDIENTE DE VALIDACIÓN).
 */
interface EngineNative {
    fun abiVersion(): Int

    fun handshake(buffer: ByteBuffer): Int

    fun start(gameDir: String, saveDir: String, options: Array<String>): Int

    fun setOption(key: String, value: String): Int

    fun getFrameStats(buffer: ByteBuffer): Int

    fun setPad(
        buttons: Int,
        leftTrigger: Int,
        rightTrigger: Int,
        thumbLx: Int,
        thumbLy: Int,
        thumbRx: Int,
        thumbRy: Int,
    )

    fun setSurface(surface: Any?)

    fun setFocus(focus: Boolean)

    fun setBackground(background: Boolean)

    fun shutdown(reason: Int): Int

    fun status(): String?

    fun lastError(): String?
}

/**
 * Implementación JNI. Enlazada a libgta4bridge.so por RegisterNatives; cargar
 * "gta4bridge" antes de usarla es responsabilidad de [Gta4Engine.load].
 */
class JniEngineNative : EngineNative {
    external override fun abiVersion(): Int

    external override fun handshake(buffer: ByteBuffer): Int

    external override fun start(gameDir: String, saveDir: String, options: Array<String>): Int

    external override fun setOption(key: String, value: String): Int

    external override fun getFrameStats(buffer: ByteBuffer): Int

    external override fun setPad(
        buttons: Int,
        leftTrigger: Int,
        rightTrigger: Int,
        thumbLx: Int,
        thumbLy: Int,
        thumbRx: Int,
        thumbRy: Int,
    )

    external override fun setSurface(surface: Any?)

    external override fun setFocus(focus: Boolean)

    external override fun setBackground(background: Boolean)

    external override fun shutdown(reason: Int): Int

    external override fun status(): String?

    external override fun lastError(): String?
}
