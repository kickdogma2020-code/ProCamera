package com.example.graphics.egl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Surface
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig as KhronosEglConfig
import javax.microedition.khronos.egl.EGLDisplay as KhronosEglDisplay

/**
 * Константа EGL_RECORDABLE_ANDROID (0x3142) для создания поверхности,
 * совместимой со входным Surface видеокодека (MediaCodec / MediaRecorder).
 */
private const val EGL_RECORDABLE_ANDROID = 0x3142
private const val EGL_OPENGL_ES3_BIT = 0x00000040

/**
 * Выборщик EGLConfig для GLSurfaceView с поддержкой OpenGL ES 3.0 и EGL_RECORDABLE_ANDROID.
 * Позволяет использовать общий EGLContext для одновременного рендера на экран и в видеокодек.
 */
class RecordableEglConfigChooser : GLSurfaceView.EGLConfigChooser {

    override fun chooseConfig(egl: EGL10, display: KhronosEglDisplay): KhronosEglConfig {
        val recordableSpec = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 0,
            EGL10.EGL_STENCIL_SIZE, 0,
            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL10.EGL_NONE
        )
        return findFirstConfig(egl, display, recordableSpec)
            ?: run {
                Log.w(TAG, "EGL_RECORDABLE_ANDROID недоступен напрямую — пробуем стандартный RGBA8888 ES 3.0")
                val fallbackSpec = intArrayOf(
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, 0,
                    EGL10.EGL_STENCIL_SIZE, 0,
                    EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                    EGL10.EGL_NONE
                )
                findFirstConfig(egl, display, fallbackSpec)
                    ?: throw IllegalStateException("Устройство не поддерживает OpenGL ES 3.0 с RGBA8888")
            }
    }

    private fun findFirstConfig(
        egl: EGL10,
        display: KhronosEglDisplay,
        spec: IntArray
    ): KhronosEglConfig? {
        val numConfigs = IntArray(1)
        if (!egl.eglChooseConfig(display, spec, null, 0, numConfigs) || numConfigs[0] <= 0) {
            return null
        }
        val configs = arrayOfNulls<KhronosEglConfig>(numConfigs[0])
        if (!egl.eglChooseConfig(display, spec, configs, configs.size, numConfigs)) {
            return null
        }
        return configs.firstOrNull { config ->
            config != null &&
                getAttrib(egl, display, config, EGL10.EGL_RED_SIZE) == 8 &&
                getAttrib(egl, display, config, EGL10.EGL_GREEN_SIZE) == 8 &&
                getAttrib(egl, display, config, EGL10.EGL_BLUE_SIZE) == 8 &&
                getAttrib(egl, display, config, EGL10.EGL_ALPHA_SIZE) == 8
        } ?: configs.firstOrNull()
    }

    private fun getAttrib(
        egl: EGL10,
        display: KhronosEglDisplay,
        config: KhronosEglConfig,
        attribute: Int
    ): Int {
        val value = IntArray(1)
        return if (egl.eglGetConfigAttrib(display, config, attribute, value)) value[0] else 0
    }

    companion object {
        private const val TAG = "RecordableConfigChooser"
    }
}

/**
 * Управляет вторичной EGL-поверхностью для записи видео с фильтрами через входной Surface кодека.
 * Работает внутри GLThread GLSurfaceView с использованием текущего EGLContext.
 */
class EncoderEglSurface(
    private val outputSurface: Surface,
    val width: Int,
    val height: Int
) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var isInitialized: Boolean = false

    fun renderFrame(
        presentationTimeNs: Long,
        drawBlock: () -> Unit
    ): Boolean {
        if (!outputSurface.isValid) {
            return false
        }
        if (!isInitialized) {
            if (!initFromCurrentContext()) {
                return false
            }
        }

        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDrawSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevReadSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val prevContext = EGL14.eglGetCurrentContext()

        return try {
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                Log.e(TAG, "Не удалось переключить EGL на поверхность видеокодека: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }

            drawBlock()

            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)
            val swapped = EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            if (!swapped) {
                Log.e(TAG, "Ошибка eglSwapBuffers для видеокодека: 0x${Integer.toHexString(EGL14.eglGetError())}")
            }
            swapped
        } finally {
            if (prevDisplay != EGL14.EGL_NO_DISPLAY && prevContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(prevDisplay, prevDrawSurface, prevReadSurface, prevContext)
            }
        }
    }

    private fun initFromCurrentContext(): Boolean {
        eglDisplay = EGL14.eglGetCurrentDisplay()
        eglContext = EGL14.eglGetCurrentContext()
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglContext == EGL14.EGL_NO_CONTEXT) {
            Log.e(TAG, "Текущий EGLDisplay/EGLContext недоступен для создания поверхности записи")
            return false
        }

        val configIdAttr = IntArray(1)
        val hasConfigId = EGL14.eglQueryContext(
            eglDisplay,
            eglContext,
            EGL14.EGL_CONFIG_ID,
            configIdAttr,
            0
        )

        val eglConfig = if (hasConfigId) {
            chooseConfigById(configIdAttr[0]) ?: chooseRecordableConfig()
        } else {
            chooseRecordableConfig()
        } ?: run {
            Log.e(TAG, "Не найден подходящий EGLConfig для поверхности видеокодека")
            return false
        }

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            eglConfig,
            outputSurface,
            surfaceAttribs,
            0
        )
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            val err = EGL14.eglGetError()
            Log.e(TAG, "Не удалось создать EGLWindowSurface для видеокодека: 0x${Integer.toHexString(err)}")
            eglSurface = EGL14.EGL_NO_SURFACE
            return false
        }

        isInitialized = true
        return true
    }

    private fun chooseConfigById(configId: Int): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_CONFIG_ID, configId,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val ok = EGL14.eglChooseConfig(eglDisplay, attrs, 0, configs, 0, 1, numConfigs, 0)
        return if (ok && numConfigs[0] > 0) configs[0] else null
    }

    private fun chooseRecordableConfig(): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val ok = EGL14.eglChooseConfig(eglDisplay, attrs, 0, configs, 0, 1, numConfigs, 0)
        return if (ok && numConfigs[0] > 0) configs[0] else null
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        isInitialized = false
    }

    companion object {
        private const val TAG = "EncoderEglSurface"
    }
}
