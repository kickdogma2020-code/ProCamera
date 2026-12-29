package com.example.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.domain.model.CameraAspectRatio
import com.example.domain.model.FlashMode
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Информация о диапазоне ручной экспозиции текущей камеры.
 */
data class ExposureCapabilities(
    val range: IntRange = 0..0,
    val stepEv: Float = 0f,
    val currentIndex: Int = 0
)

/**
 * Контроллер CameraX: управляет жизненным циклом камеры, переключением объективов,
 * вспышкой/фонариком, тап-фокусом, ручной экспозицией, соотношением сторон (4:3, 16:9, 1:1)
 * и подачей кадров в SurfaceTexture OpenGL-рендерера + в ImageAnalysis (MediaPipe).
 */
class CameraController(
    private val context: Context,
    private val onAnalyzeFrame: (ImageProxy) -> Unit,
    private val onCameraStreamConfigured: (
        displayWidth: Int,
        displayHeight: Int,
        isFrontCamera: Boolean,
        bufferWidth: Int,
        bufferHeight: Int
    ) -> Unit,
    private val onExposureCapabilitiesChanged: (ExposureCapabilities) -> Unit,
    private val onError: (String) -> Unit
) {

    private val appContext = context.applicationContext
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null

    private var targetSurfaceTexture: SurfaceTexture? = null
    private var targetSurface: Surface? = null

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var currentIsFrontCamera: Boolean = false
    private var currentAspectRatio: CameraAspectRatio = CameraAspectRatio.RATIO_4_3
    private var currentFlashMode: FlashMode = FlashMode.OFF

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        surfaceTexture: SurfaceTexture,
        isFrontCamera: Boolean,
        aspectRatio: CameraAspectRatio,
        flashMode: FlashMode
    ) {
        currentLifecycleOwner = lifecycleOwner
        targetSurfaceTexture = surfaceTexture
        currentIsFrontCamera = isFrontCamera
        currentAspectRatio = aspectRatio
        currentFlashMode = flashMode

        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                bindUseCasesInternal(provider, lifecycleOwner, surfaceTexture)
            } catch (e: Throwable) {
                val message = "Ошибка инициализации камеры: ${e.message ?: "неизвестный сбой"}"
                Log.e(TAG, message, e)
                onError(message)
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun bindUseCasesInternal(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        surfaceTexture: SurfaceTexture
    ) {
        val preferredSelector = if (currentIsFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        val selector = when {
            provider.hasCamera(preferredSelector) -> preferredSelector
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> {
                currentIsFrontCamera = false
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> {
                currentIsFrontCamera = true
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            else -> {
                onError("На устройстве не найдена доступная камера")
                return
            }
        }

        val resolutionSelector = buildResolutionSelector(currentAspectRatio)

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()

        preview.setSurfaceProvider(ContextCompat.getMainExecutor(appContext)) { request ->
            val resolution = request.resolution
            // Сохраняем ТОЧНЫЙ родной размер буфера сенсора (обычно landscape, например 1920x1080 или 1440x1080)
            surfaceTexture.setDefaultBufferSize(resolution.width, resolution.height)

            val initialStreamW = minOf(resolution.width, resolution.height)
            val initialStreamH = maxOf(resolution.width, resolution.height)
            onCameraStreamConfigured(
                initialStreamW,
                initialStreamH,
                currentIsFrontCamera,
                resolution.width,
                resolution.height
            )

            // Подписываемся на реальные cropRect и rotationDegrees, чтобы исключить вертикальное/горизонтальное растяжение
            request.setTransformationInfoListener(ContextCompat.getMainExecutor(appContext)) { info ->
                val crop = info.cropRect
                val cropW = crop.width().coerceAtLeast(1)
                val cropH = crop.height().coerceAtLeast(1)
                val rotated = info.rotationDegrees == 90 || info.rotationDegrees == 270
                val displayW = if (rotated) cropH else cropW
                val displayH = if (rotated) cropW else cropH
                onCameraStreamConfigured(
                    displayW,
                    displayH,
                    currentIsFrontCamera,
                    resolution.width,
                    resolution.height
                )
            }

            targetSurface?.release()
            val newSurface = Surface(surfaceTexture)
            targetSurface = newSurface

            request.provideSurface(newSurface, ContextCompat.getMainExecutor(appContext)) { result ->
                Log.d(TAG, "SurfaceTexture отпущен CameraX (code=${result.resultCode})")
            }
        }

        val analysisResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(640, 480),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(analysisResolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .apply {
                setAnalyzer(analysisExecutor) { imageProxy ->
                    onAnalyzeFrame(imageProxy)
                }
            }

        try {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                preview,
                imageAnalysis
            )
            previewUseCase = preview
            imageAnalysisUseCase = imageAnalysis
            activeCamera = camera

            applyFlashMode(currentFlashMode)
            publishExposureCapabilities(camera)
        } catch (e: Throwable) {
            val message = "Не удалось запустить камеру: ${e.message ?: "неизвестная ошибка"}"
            Log.e(TAG, message, e)
            onError(message)
        }
    }

    private fun buildResolutionSelector(aspectRatio: CameraAspectRatio): ResolutionSelector {
        val (strategy, targetSize) = when (aspectRatio) {
            CameraAspectRatio.FULL,
            CameraAspectRatio.RATIO_16_9 ->
                AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY to Size(1920, 1080)
            CameraAspectRatio.RATIO_4_3,
            CameraAspectRatio.RATIO_1_1 ->
                AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY to Size(1440, 1080)
        }
        return ResolutionSelector.Builder()
            .setAspectRatioStrategy(strategy)
            .setResolutionStrategy(
                ResolutionStrategy(
                    targetSize,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()
    }

    fun switchCamera(isFrontCamera: Boolean) {
        currentIsFrontCamera = isFrontCamera
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return
        val texture = targetSurfaceTexture ?: return
        bindUseCasesInternal(provider, lifecycleOwner, texture)
    }

    fun setAspectRatio(aspectRatio: CameraAspectRatio) {
        if (currentAspectRatio == aspectRatio) return
        currentAspectRatio = aspectRatio
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return
        val texture = targetSurfaceTexture ?: return
        bindUseCasesInternal(provider, lifecycleOwner, texture)
    }

    /**
     * Управляет фонариком / подсветкой камеры (для фото- и видеосъёмки).
     */
    fun applyFlashMode(flashMode: FlashMode) {
        currentFlashMode = flashMode
        val camera = activeCamera ?: return
        if (!camera.cameraInfo.hasFlashUnit()) return
        val enableTorch = flashMode == FlashMode.TORCH || flashMode == FlashMode.ON
        camera.cameraControl.enableTorch(enableTorch)
    }

    /**
     * Временно поджигает вспышку при съёмке фото, если выбран режим FlashMode.ON.
     */
    fun setTemporaryFlash(enabled: Boolean) {
        val camera = activeCamera ?: return
        if (!camera.cameraInfo.hasFlashUnit()) return
        camera.cameraControl.enableTorch(enabled)
    }

    fun hasFlashUnit(): Boolean = activeCamera?.cameraInfo?.hasFlashUnit() == true

    /**
     * Выполняет автофокус и замер экспозиции по нормализованной точке нажатия (0f..1f).
     */
    fun focusAt(normalizedX: Float, normalizedY: Float) {
        val camera = activeCamera ?: return
        val clampedX = normalizedX.coerceIn(0f, 1f)
        val clampedY = normalizedY.coerceIn(0f, 1f)
        val pointFactory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val meteringPoint = pointFactory.createPoint(clampedX, clampedY)
        val action = FocusMeteringAction.Builder(
            meteringPoint,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        )
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    /**
     * Устанавливает ручную компенсацию экспозиции по индексу из диапазона устройства.
     */
    fun setExposureCompensationIndex(index: Int) {
        val camera = activeCamera ?: return
        val state = camera.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val range = state.exposureCompensationRange
        val clamped = index.coerceIn(range.lower, range.upper)
        camera.cameraControl.setExposureCompensationIndex(clamped)
    }

    private fun publishExposureCapabilities(camera: Camera) {
        val state = camera.cameraInfo.exposureState
        if (state.isExposureCompensationSupported) {
            val range = state.exposureCompensationRange
            onExposureCapabilitiesChanged(
                ExposureCapabilities(
                    range = range.lower..range.upper,
                    stepEv = state.exposureCompensationStep.toFloat(),
                    currentIndex = state.exposureCompensationIndex
                )
            )
        } else {
            onExposureCapabilitiesChanged(ExposureCapabilities())
        }
    }

    fun unbind() {
        try {
            cameraProvider?.unbindAll()
        } catch (e: Throwable) {
            Log.w(TAG, "Ошибка отвязки CameraX: ${e.message}")
        }
        activeCamera = null
        previewUseCase = null
        imageAnalysisUseCase = null
    }

    fun release() {
        unbind()
        targetSurface?.release()
        targetSurface = null
        analysisExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraController"
    }
}
