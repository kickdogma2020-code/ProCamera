package com.example.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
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
 * Аппаратные возможности Camera2 выбранного сенсора для безопасного включения режимов качества.
 */
private data class SensorQualityCapabilities(
    val supportsHqNoiseReduction: Boolean = false,
    val supportsHqEdge: Boolean = false,
    val supportsHqColorAberration: Boolean = false,
    val supportsOpticalStabilization: Boolean = false,
    val supportsVideoStabilization: Boolean = false
)

/**
 * Контроллер CameraX: управляет жизненным циклом камеры, переключением объективов,
 * аппаратным расширением ExtensionMode.HDR (с безопасным откатом), параметрами качества
 * через Camera2Interop (шумоподавление, резкость, подавление аберраций, OIS/EIS),
 * вспышкой/фонариком, тап-фокусом, ручной экспозицией, соотношением сторон
 * и подачей высокодетализированного потока в SurfaceTexture OpenGL-рендерера + ImageAnalysis (MediaPipe).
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
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val cameraManager: CameraManager? =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null

    private var targetSurfaceTexture: SurfaceTexture? = null
    private var targetSurface: Surface? = null

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var currentIsFrontCamera: Boolean = false
    private var currentAspectRatio: CameraAspectRatio = CameraAspectRatio.FULL
    private var currentFlashMode: FlashMode = FlashMode.OFF

    @Volatile
    var isHdrExtensionActive: Boolean = false
        private set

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

                // Запрашиваем ExtensionsManager для проверки аппаратного HDR без блокировки запуска камеры
                val extFuture = ExtensionsManager.getInstanceAsync(appContext, provider)
                extFuture.addListener({
                    extensionsManager = try {
                        extFuture.get()
                    } catch (extError: Throwable) {
                        Log.w(TAG, "CameraX Extensions недоступны: ${extError.message}")
                        null
                    }
                    bindUseCasesInternal(provider, lifecycleOwner, surfaceTexture)
                }, mainExecutor)
            } catch (e: Throwable) {
                val message = "Ошибка инициализации камеры: ${e.message ?: "неизвестный сбой"}"
                Log.e(TAG, message, e)
                onError(message)
            }
        }, mainExecutor)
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
        val baseSelector = when {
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

        val capabilities = querySensorQualityCapabilities(currentIsFrontCamera)
        val previewResolutionSelector = buildHighResolutionSelector(currentAspectRatio)
        val analysisResolutionSelector = buildHighResolutionSelector(currentAspectRatio)

        val preview = buildHighQualityPreview(
            resolutionSelector = previewResolutionSelector,
            capabilities = capabilities,
            surfaceTexture = surfaceTexture
        )
        val imageCapture = buildHighQualityImageCapture(
            resolutionSelector = previewResolutionSelector,
            capabilities = capabilities
        )
        val imageAnalysis = buildHighQualityImageAnalysis(
            resolutionSelector = analysisResolutionSelector
        )

        val hdrSelector = resolveHdrCameraSelector(baseSelector)
        val boundCamera = tryBindUseCaseCombinations(
            provider = provider,
            lifecycleOwner = lifecycleOwner,
            baseSelector = baseSelector,
            hdrSelector = hdrSelector,
            preview = preview,
            imageCapture = imageCapture,
            imageAnalysis = imageAnalysis
        )

        if (boundCamera != null) {
            activeCamera = boundCamera
            applyFlashMode(currentFlashMode)
            publishExposureCapabilities(boundCamera)
            Log.i(
                TAG,
                "Камера привязана: front=$currentIsFrontCamera, hdr=$isHdrExtensionActive, " +
                    "imageCapture=${imageCaptureUseCase != null}, caps=$capabilities"
            )
        }
    }

    /**
     * Проверяет поддержку аппаратного ExtensionMode.HDR для текущего объектива.
     */
    private fun resolveHdrCameraSelector(baseSelector: CameraSelector): CameraSelector? {
        val manager = extensionsManager ?: return null
        return try {
            if (manager.isExtensionAvailable(baseSelector, ExtensionMode.HDR)) {
                manager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
            } else {
                null
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Не удалось получить HDR CameraSelector: ${e.message}")
            null
        }
    }

    /**
     * Последовательно пытается привязать оптимальную конфигурацию потоков:
     * 1) HDR + Preview + ImageCapture + ImageAnalysis
     * 2) HDR + Preview + ImageAnalysis
     * 3) Базовый сенсор + Preview + ImageCapture + ImageAnalysis
     * 4) Базовый сенсор + Preview + ImageAnalysis (гарантированный безопасный откат)
     */
    private fun tryBindUseCaseCombinations(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        baseSelector: CameraSelector,
        hdrSelector: CameraSelector?,
        preview: Preview,
        imageCapture: ImageCapture,
        imageAnalysis: ImageAnalysis
    ): Camera? {
        val attempts = buildList {
            if (hdrSelector != null) {
                add(BindAttempt(hdrSelector, includeImageCapture = true, usesHdr = true, label = "HDR+Preview+Capture+Analysis"))
                add(BindAttempt(hdrSelector, includeImageCapture = false, usesHdr = true, label = "HDR+Preview+Analysis"))
            }
            add(BindAttempt(baseSelector, includeImageCapture = true, usesHdr = false, label = "Standard+Preview+Capture+Analysis"))
            add(BindAttempt(baseSelector, includeImageCapture = false, usesHdr = false, label = "Standard+Preview+Analysis"))
        }

        var lastError: Throwable? = null
        for (attempt in attempts) {
            try {
                provider.unbindAll()
                val camera = if (attempt.includeImageCapture) {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        attempt.selector,
                        preview,
                        imageCapture,
                        imageAnalysis
                    )
                } else {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        attempt.selector,
                        preview,
                        imageAnalysis
                    )
                }
                previewUseCase = preview
                imageCaptureUseCase = if (attempt.includeImageCapture) imageCapture else null
                imageAnalysisUseCase = imageAnalysis
                isHdrExtensionActive = attempt.usesHdr
                Log.d(TAG, "Успешная привязка конфигурации: ${attempt.label}")
                return camera
            } catch (e: Throwable) {
                lastError = e
                Log.w(TAG, "Конфигурация ${attempt.label} не поддерживается, пробуем откат: ${e.message}")
            }
        }

        isHdrExtensionActive = false
        val message = "Не удалось запустить камеру: ${lastError?.message ?: "неизвестная ошибка"}"
        Log.e(TAG, message, lastError)
        onError(message)
        return null
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildHighQualityPreview(
        resolutionSelector: ResolutionSelector,
        capabilities: SensorQualityCapabilities,
        surfaceTexture: SurfaceTexture
    ): Preview {
        val builder = Preview.Builder()
            .setResolutionSelector(resolutionSelector)

        applyHighQualityCaptureOptions(
            extender = Camera2Interop.Extender(builder),
            capabilities = capabilities
        )

        val preview = builder.build()
        preview.setSurfaceProvider(mainExecutor) { request ->
            val resolution = request.resolution
            // Сохраняем ТОЧНЫЙ родной размер буфера сенсора (например 1920x1080 или 1440x1080)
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

            // Подписываемся на реальные cropRect и rotationDegrees, чтобы исключить искажения геометрии
            request.setTransformationInfoListener(mainExecutor) { info ->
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

            request.provideSurface(newSurface, mainExecutor) { result ->
                Log.d(TAG, "SurfaceTexture отпущен CameraX (code=${result.resultCode})")
            }
        }
        return preview
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildHighQualityImageCapture(
        resolutionSelector: ResolutionSelector,
        capabilities: SensorQualityCapabilities
    ): ImageCapture {
        val builder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(resolutionSelector)

        applyHighQualityCaptureOptions(
            extender = Camera2Interop.Extender(builder),
            capabilities = capabilities
        )

        return builder.build()
    }

    private fun buildHighQualityImageAnalysis(
        resolutionSelector: ResolutionSelector
    ): ImageAnalysis {
        return ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .apply {
                setAnalyzer(analysisExecutor) { imageProxy ->
                    onAnalyzeFrame(imageProxy)
                }
            }
    }

    /**
     * Принудительно активирует максимальное качество ISP-обработки и доступную стабилизацию
     * через Camera2Interop до попадания кадра в OpenGL-шейдеры.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun <T> applyHighQualityCaptureOptions(
        extender: Camera2Interop.Extender<T>,
        capabilities: SensorQualityCapabilities
    ) {
        if (capabilities.supportsHqNoiseReduction) {
            extender.setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE,
                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
            )
        }
        if (capabilities.supportsHqEdge) {
            extender.setCaptureRequestOption(
                CaptureRequest.EDGE_MODE,
                CaptureRequest.EDGE_MODE_HIGH_QUALITY
            )
        }
        if (capabilities.supportsHqColorAberration) {
            extender.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
            )
        }
        if (capabilities.supportsOpticalStabilization) {
            extender.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }
        if (capabilities.supportsVideoStabilization) {
            extender.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        }
    }

    /**
     * Определяет поддерживаемые режимы качества Camera2 для выбранного объектива,
     * чтобы не передавать неподдерживаемые опции на старых/бюджетных HAL.
     */
    private fun querySensorQualityCapabilities(isFrontCamera: Boolean): SensorQualityCapabilities {
        val manager = cameraManager ?: return SensorQualityCapabilities()
        val desiredFacing = if (isFrontCamera) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        return try {
            val matchedCharacteristics = manager.cameraIdList
                .asSequence()
                .map { id -> manager.getCameraCharacteristics(id) }
                .firstOrNull { chars -> chars.get(CameraCharacteristics.LENS_FACING) == desiredFacing }
                ?: return SensorQualityCapabilities()

            val nrModes = matchedCharacteristics.get(
                CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
            )
            val edgeModes = matchedCharacteristics.get(
                CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES
            )
            val aberrationModes = matchedCharacteristics.get(
                CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES
            )
            val oisModes = matchedCharacteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
            )
            val videoStabModes = matchedCharacteristics.get(
                CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
            )

            SensorQualityCapabilities(
                supportsHqNoiseReduction = nrModes?.contains(
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                ) == true,
                supportsHqEdge = edgeModes?.contains(
                    CaptureRequest.EDGE_MODE_HIGH_QUALITY
                ) == true,
                supportsHqColorAberration = aberrationModes?.contains(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                ) == true,
                supportsOpticalStabilization = oisModes?.contains(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                ) == true,
                supportsVideoStabilization = videoStabModes?.contains(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                ) == true
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Не удалось прочитать характеристики Camera2: ${e.message}")
            SensorQualityCapabilities()
        }
    }

    /**
     * Формирует ResolutionSelector с приоритетом максимально высокого разрешения
     * без апскейлинга: от 1920x1080 для 16:9 / FULL и от 1440x1080 для 4:3 / 1:1.
     */
    private fun buildHighResolutionSelector(aspectRatio: CameraAspectRatio): ResolutionSelector {
        val (aspectStrategy, targetSize) = when (aspectRatio) {
            CameraAspectRatio.FULL,
            CameraAspectRatio.RATIO_16_9 ->
                AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY to HIGH_RES_16_9
            CameraAspectRatio.RATIO_4_3,
            CameraAspectRatio.RATIO_1_1 ->
                AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY to HIGH_RES_4_3
        }
        return ResolutionSelector.Builder()
            .setAspectRatioStrategy(aspectStrategy)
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
        imageCaptureUseCase = null
        imageAnalysisUseCase = null
        isHdrExtensionActive = false
    }

    fun release() {
        unbind()
        targetSurface?.release()
        targetSurface = null
        analysisExecutor.shutdown()
    }

    private data class BindAttempt(
        val selector: CameraSelector,
        val includeImageCapture: Boolean,
        val usesHdr: Boolean,
        val label: String
    )

    companion object {
        private const val TAG = "CameraController"
        private val HIGH_RES_16_9 = Size(1920, 1080)
        private val HIGH_RES_4_3 = Size(1440, 1080)
    }
}
