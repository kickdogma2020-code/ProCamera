package com.example.graphics.egl

import android.opengl.GLES30
import android.util.Log
import com.example.domain.model.FaceRetouchMask
import com.example.domain.model.FilterParams
import com.example.domain.model.RetouchParams
import com.example.graphics.shader.CameraShaders

/**
 * Обёртка над скомпилированной программой OpenGL ES 3.0 и кэшем uniform-переменных.
 */
class ShaderProgram {

    val programId: Int

    // Атрибуты и системные матрицы
    private val uMvpMatrix: Int
    private val uTexMatrix: Int
    private val uCameraTexture: Int
    private val uTexelSize: Int

    // Управление эффектом
    private val uShowOriginal: Int
    private val uFilterIntensity: Int
    private val uTime: Int

    // Цветокоррекция
    private val uColorMatrix: Int
    private val uColorOffset: Int
    private val uShadowTint: Int
    private val uHighlightTint: Int
    private val uExposure: Int
    private val uContrast: Int
    private val uSaturation: Int
    private val uTemperature: Int
    private val uTint: Int
    private val uVignetteStrength: Int
    private val uVignetteSoftness: Int
    private val uGrainAmount: Int
    private val uBlackLift: Int
    private val uClarity: Int

    // Оптические, цветовые и 3D-портретные параметры
    private val uHalationStrength: Int
    private val uBloomStrength: Int
    private val uChromaticAberration: Int
    private val uSkinToneProtect: Int
    private val uYellowSuppress: Int
    private val uStudioLight3D: Int
    private val uSubsurfaceScattering: Int
    private val uSmileEnhance: Int

    // Портретная ретушь и 2D/3D координаты лица
    private val uFaceDetected: Int
    private val uFaceCenter: Int
    private val uFaceRadii: Int
    private val uFaceRotation: Int
    private val uLeftEye: Int
    private val uRightEye: Int
    private val uEyeRadius: Int
    private val uNosePos: Int
    private val uHeadYawPitch: Int
    private val uMouthCenter: Int
    private val uMouthRadii: Int
    private val uSkinSmoothing: Int
    private val uEyeBrightening: Int
    private val uSkinToneWarmth: Int

    init {
        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, CameraShaders.VERTEX_SHADER)
        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, CameraShaders.FRAGMENT_SHADER)
        programId = linkProgram(vertexShader, fragmentShader)

        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)

        uMvpMatrix = GLES30.glGetUniformLocation(programId, "uMvpMatrix")
        uTexMatrix = GLES30.glGetUniformLocation(programId, "uTexMatrix")
        uCameraTexture = GLES30.glGetUniformLocation(programId, "uCameraTexture")
        uTexelSize = GLES30.glGetUniformLocation(programId, "uTexelSize")

        uShowOriginal = GLES30.glGetUniformLocation(programId, "uShowOriginal")
        uFilterIntensity = GLES30.glGetUniformLocation(programId, "uFilterIntensity")
        uTime = GLES30.glGetUniformLocation(programId, "uTime")

        uColorMatrix = GLES30.glGetUniformLocation(programId, "uColorMatrix")
        uColorOffset = GLES30.glGetUniformLocation(programId, "uColorOffset")
        uShadowTint = GLES30.glGetUniformLocation(programId, "uShadowTint")
        uHighlightTint = GLES30.glGetUniformLocation(programId, "uHighlightTint")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uContrast = GLES30.glGetUniformLocation(programId, "uContrast")
        uSaturation = GLES30.glGetUniformLocation(programId, "uSaturation")
        uTemperature = GLES30.glGetUniformLocation(programId, "uTemperature")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uVignetteStrength = GLES30.glGetUniformLocation(programId, "uVignetteStrength")
        uVignetteSoftness = GLES30.glGetUniformLocation(programId, "uVignetteSoftness")
        uGrainAmount = GLES30.glGetUniformLocation(programId, "uGrainAmount")
        uBlackLift = GLES30.glGetUniformLocation(programId, "uBlackLift")
        uClarity = GLES30.glGetUniformLocation(programId, "uClarity")

        uHalationStrength = GLES30.glGetUniformLocation(programId, "uHalationStrength")
        uBloomStrength = GLES30.glGetUniformLocation(programId, "uBloomStrength")
        uChromaticAberration = GLES30.glGetUniformLocation(programId, "uChromaticAberration")
        uSkinToneProtect = GLES30.glGetUniformLocation(programId, "uSkinToneProtect")
        uYellowSuppress = GLES30.glGetUniformLocation(programId, "uYellowSuppress")
        uStudioLight3D = GLES30.glGetUniformLocation(programId, "uStudioLight3D")
        uSubsurfaceScattering = GLES30.glGetUniformLocation(programId, "uSubsurfaceScattering")
        uSmileEnhance = GLES30.glGetUniformLocation(programId, "uSmileEnhance")

        uFaceDetected = GLES30.glGetUniformLocation(programId, "uFaceDetected")
        uFaceCenter = GLES30.glGetUniformLocation(programId, "uFaceCenter")
        uFaceRadii = GLES30.glGetUniformLocation(programId, "uFaceRadii")
        uFaceRotation = GLES30.glGetUniformLocation(programId, "uFaceRotation")
        uLeftEye = GLES30.glGetUniformLocation(programId, "uLeftEye")
        uRightEye = GLES30.glGetUniformLocation(programId, "uRightEye")
        uEyeRadius = GLES30.glGetUniformLocation(programId, "uEyeRadius")
        uNosePos = GLES30.glGetUniformLocation(programId, "uNosePos")
        uHeadYawPitch = GLES30.glGetUniformLocation(programId, "uHeadYawPitch")
        uMouthCenter = GLES30.glGetUniformLocation(programId, "uMouthCenter")
        uMouthRadii = GLES30.glGetUniformLocation(programId, "uMouthRadii")
        uSkinSmoothing = GLES30.glGetUniformLocation(programId, "uSkinSmoothing")
        uEyeBrightening = GLES30.glGetUniformLocation(programId, "uEyeBrightening")
        uSkinToneWarmth = GLES30.glGetUniformLocation(programId, "uSkinToneWarmth")
    }

    fun use() {
        GLES30.glUseProgram(programId)
    }

    fun bindFrameUniforms(
        mvpMatrix: FloatArray,
        texMatrix: FloatArray,
        texelWidth: Float,
        texelHeight: Float,
        showOriginal: Boolean,
        filterIntensity: Float,
        timeSeconds: Float,
        params: FilterParams,
        retouch: RetouchParams,
        faceMask: FaceRetouchMask
    ) {
        GLES30.glUniform1i(uCameraTexture, 0)
        GLES30.glUniformMatrix4fv(uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        GLES30.glUniform2f(uTexelSize, texelWidth, texelHeight)

        GLES30.glUniform1i(uShowOriginal, if (showOriginal) 1 else 0)
        GLES30.glUniform1f(uFilterIntensity, filterIntensity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uTime, timeSeconds)

        GLES30.glUniformMatrix3fv(uColorMatrix, 1, false, params.colorMatrix, 0)
        GLES30.glUniform3fv(uColorOffset, 1, params.colorOffset, 0)
        GLES30.glUniform3fv(uShadowTint, 1, params.shadowTint, 0)
        GLES30.glUniform3fv(uHighlightTint, 1, params.highlightTint, 0)
        GLES30.glUniform1f(uExposure, params.exposure)
        GLES30.glUniform1f(uContrast, params.contrast)
        GLES30.glUniform1f(uSaturation, params.saturation)
        GLES30.glUniform1f(uTemperature, params.temperature)
        GLES30.glUniform1f(uTint, params.tint)
        GLES30.glUniform1f(uVignetteStrength, params.vignetteStrength)
        GLES30.glUniform1f(uVignetteSoftness, params.vignetteSoftness)
        GLES30.glUniform1f(uGrainAmount, params.grainAmount)
        GLES30.glUniform1f(uBlackLift, params.blackLift)
        GLES30.glUniform1f(uClarity, params.clarity)

        GLES30.glUniform1f(uHalationStrength, params.halationStrength)
        GLES30.glUniform1f(uBloomStrength, params.bloomStrength)
        GLES30.glUniform1f(uChromaticAberration, params.chromaticAberration)
        GLES30.glUniform1f(uSkinToneProtect, params.skinToneProtect)
        GLES30.glUniform1f(uYellowSuppress, params.yellowSuppress)
        GLES30.glUniform1f(uStudioLight3D, params.studioLight3D)
        GLES30.glUniform1f(uSubsurfaceScattering, params.subsurfaceScattering)
        GLES30.glUniform1f(uSmileEnhance, params.smileEnhance)

        GLES30.glUniform1i(uFaceDetected, if (faceMask.isDetected) 1 else 0)
        GLES30.glUniform2f(uFaceCenter, faceMask.centerX, faceMask.centerY)
        GLES30.glUniform2f(uFaceRadii, faceMask.radiusX, faceMask.radiusY)
        GLES30.glUniform1f(uFaceRotation, faceMask.rotationRadians)
        GLES30.glUniform2f(uLeftEye, faceMask.leftEyeX, faceMask.leftEyeY)
        GLES30.glUniform2f(uRightEye, faceMask.rightEyeX, faceMask.rightEyeY)
        GLES30.glUniform1f(uEyeRadius, faceMask.eyeRadius)
        GLES30.glUniform3f(uNosePos, faceMask.noseX, faceMask.noseY, faceMask.noseZ)
        GLES30.glUniform2f(uHeadYawPitch, faceMask.headYaw, faceMask.headPitch)
        GLES30.glUniform2f(uMouthCenter, faceMask.mouthCenterX, faceMask.mouthCenterY)
        GLES30.glUniform2f(uMouthRadii, faceMask.mouthRadiusX, faceMask.mouthRadiusY)

        val clampedRetouch = retouch.clamped
        GLES30.glUniform1f(uSkinSmoothing, clampedRetouch.skinSmoothing)
        GLES30.glUniform1f(uEyeBrightening, clampedRetouch.eyeBrightening)
        GLES30.glUniform1f(uSkinToneWarmth, clampedRetouch.skinToneWarmth)
    }

    fun release() {
        GLES30.glDeleteProgram(programId)
    }

    companion object {
        private const val TAG = "ShaderProgram"

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            if (shader == 0) {
                throw IllegalStateException("Не удалось создать шейдер OpenGL ES (type=$type)")
            }
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)

            val compileStatus = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compileStatus, 0)
            if (compileStatus[0] == 0) {
                val infoLog = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                Log.e(TAG, "Ошибка компиляции шейдера ($type):\n$infoLog")
                throw IllegalStateException("Ошибка компиляции GLSL-шейдера: $infoLog")
            }
            return shader
        }

        private fun linkProgram(vertexShader: Int, fragmentShader: Int): Int {
            val program = GLES30.glCreateProgram()
            if (program == 0) {
                throw IllegalStateException("Не удалось создать программу OpenGL ES")
            }
            GLES30.glAttachShader(program, vertexShader)
            GLES30.glAttachShader(program, fragmentShader)
            GLES30.glLinkProgram(program)

            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val infoLog = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                Log.e(TAG, "Ошибка линковки программы:\n$infoLog")
                throw IllegalStateException("Ошибка линковки GLSL-программы: $infoLog")
            }
            return program
        }
    }
}
