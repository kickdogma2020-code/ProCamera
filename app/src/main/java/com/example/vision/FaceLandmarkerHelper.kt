package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.domain.model.FaceRetouchMask
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.io.Closeable
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Помощник анализа лица на базе MediaPipe Face Landmarker (из assets/face_landmarker.task).
 * Принимает кадры CameraX ImageAnalysis в реальном времени, вычисляет координаты маски кожи,
 * контура лица и глаз (с учётом поворота и зеркалирования фронтальной камеры) и сглаживает их
 * экспоненциальным фильтром для стабильного отображения в OpenGL-шейдере.
 */
class FaceLandmarkerHelper(
    context: Context,
    private val modelAssetPath: String = DEFAULT_MODEL_ASSET,
    private val onMaskUpdated: (FaceRetouchMask) -> Unit,
    private val onModelUnavailable: (String) -> Unit = {}
) : Closeable {

    private val appContext = context.applicationContext
    private var faceLandmarker: FaceLandmarker? = null

    @Volatile
    private var isFrontCamera: Boolean = false

    @Volatile
    private var isClosed: Boolean = false

    @Volatile
    private var smoothedMask: FaceRetouchMask = FaceRetouchMask.Empty

    @Volatile
    private var lastFrameTimestampMs: Long = 0L

    @Volatile
    private var consecutiveMisses: Int = 0

    @Volatile
    var isAvailable: Boolean = false
        private set

    init {
        initializeLandmarker()
    }

    private fun initializeLandmarker() {
        if (!assetExists(modelAssetPath)) {
            val msg = "Модель $modelAssetPath не найдена в assets. Фильтры работают в обычном режиме."
            Log.w(TAG, msg)
            isAvailable = false
            onModelUnavailable(msg)
            return
        }

        try {
            val baseOptions = BaseOptions.builder()
                .setDelegate(Delegate.CPU)
                .setModelAssetPath(modelAssetPath)
                .build()

            val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.5f)
                .setMinFacePresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setOutputFaceBlendshapes(false)
                .setResultListener(this::handleLandmarkerResult)
                .setErrorListener { error ->
                    Log.e(TAG, "Ошибка MediaPipe Face Landmarker: ${error.message}")
                }
                .build()

            faceLandmarker = FaceLandmarker.createFromOptions(appContext, options)
            isAvailable = true
            Log.i(TAG, "MediaPipe Face Landmarker успешно инициализирован из $modelAssetPath")
        } catch (e: Throwable) {
            isAvailable = false
            val msg = "Не удалось инициализировать трекер лица: ${e.message ?: "неизвестная ошибка"}"
            Log.e(TAG, msg, e)
            onModelUnavailable(msg)
        }
    }

    private fun assetExists(path: String): Boolean {
        return try {
            appContext.assets.open(path).use { true }
        } catch (_: Exception) {
            false
        }
    }

    fun setFrontCamera(frontCamera: Boolean) {
        isFrontCamera = frontCamera
        resetMask()
    }

    /**
     * Анализирует кадр CameraX ImageAnalysis (формат OUTPUT_IMAGE_FORMAT_RGBA_8888).
     * Всегда безопасно освобождает ImageProxy.
     */
    fun analyzeImageProxy(imageProxy: ImageProxy) {
        val landmarker = faceLandmarker
        if (isClosed || !isAvailable || landmarker == null) {
            imageProxy.close()
            return
        }

        try {
            val width = imageProxy.width
            val height = imageProxy.height
            val plane = imageProxy.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            buffer.rewind()

            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val rowPadding = rowStride - pixelStride * width

            val rawBitmap = if (rowPadding == 0) {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                    copyPixelsFromBuffer(buffer)
                }
            } else {
                val paddedWidth = width + rowPadding / pixelStride
                val paddedBitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                paddedBitmap.copyPixelsFromBuffer(buffer)
                Bitmap.createBitmap(paddedBitmap, 0, 0, width, height).also {
                    paddedBitmap.recycle()
                }
            }

            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
            val transformedBitmap = transformBitmap(rawBitmap, rotationDegrees, isFrontCamera)
            if (transformedBitmap !== rawBitmap) {
                rawBitmap.recycle()
            }

            val mpImage = BitmapImageBuilder(transformedBitmap).build()
            val frameTimeMs = max(SystemClock.uptimeMillis(), lastFrameTimestampMs + 1L)
            lastFrameTimestampMs = frameTimeMs

            landmarker.detectAsync(mpImage, frameTimeMs)
        } catch (e: Throwable) {
            Log.w(TAG, "Сбой анализа кадра FaceLandmarker: ${e.message}")
        } finally {
            imageProxy.close()
        }
    }

    private fun transformBitmap(source: Bitmap, rotationDegrees: Int, mirrorX: Boolean): Bitmap {
        if (rotationDegrees == 0 && !mirrorX) return source
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorX) {
            matrix.postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun handleLandmarkerResult(result: FaceLandmarkerResult, input: MPImage) {
        if (isClosed) return
        val landmarks = result.faceLandmarks().firstOrNull()
        if (landmarks == null || landmarks.size < 468) {
            consecutiveMisses++
            if (consecutiveMisses >= MISS_THRESHOLD) {
                smoothedMask = FaceRetouchMask.Empty
                onMaskUpdated(FaceRetouchMask.Empty)
            }
            return
        }

        consecutiveMisses = 0

        // Границы овала лица по набору ключевых точек MediaPipe Face Mesh
        var minX = 1f
        var maxX = 0f
        var minY = 1f
        var maxY = 0f
        for (index in FACE_OVAL_INDICES) {
            val pt = landmarks[index]
            minX = min(minX, pt.x())
            maxX = max(maxX, pt.x())
            minY = min(minY, pt.y())
            maxY = max(maxY, pt.y())
        }

        val centerX = ((minX + maxX) * 0.5f).coerceIn(0f, 1f)
        val centerY = ((minY + maxY) * 0.5f).coerceIn(0f, 1f)
        val radiusX = ((maxX - minX) * 0.56f).coerceIn(0.06f, 0.55f)
        val radiusY = ((maxY - minY) * 0.58f).coerceIn(0.08f, 0.65f)

        // Центры левого и правого глаза (в координатах уже отзеркаленного изображения)
        val leftEyeX = LEFT_EYE_INDICES.map { landmarks[it].x() }.average().toFloat().coerceIn(0f, 1f)
        val leftEyeY = LEFT_EYE_INDICES.map { landmarks[it].y() }.average().toFloat().coerceIn(0f, 1f)
        val rightEyeX = RIGHT_EYE_INDICES.map { landmarks[it].x() }.average().toFloat().coerceIn(0f, 1f)
        val rightEyeY = RIGHT_EYE_INDICES.map { landmarks[it].y() }.average().toFloat().coerceIn(0f, 1f)

        val eyeDistance = hypot(rightEyeX - leftEyeX, rightEyeY - leftEyeY)
        val rollRadians = atan2(rightEyeY - leftEyeY, rightEyeX - leftEyeX)
        val eyeRadius = (eyeDistance * 0.28f).coerceIn(0.02f, 0.12f)

        // 3D-координаты кончика носа и оценка поворота головы (yaw / pitch) для виртуального 3D-софтбокса
        val noseTip = landmarks[NOSE_TIP_INDEX]
        val noseX = noseTip.x().coerceIn(0f, 1f)
        val noseY = noseTip.y().coerceIn(0f, 1f)
        val noseZ = noseTip.z().coerceIn(-0.5f, 0.5f)
        val headYaw = ((noseX - centerX) / max(radiusX, 0.08f)).coerceIn(-1f, 1f)
        val eyeMidY = (leftEyeY + rightEyeY) * 0.5f
        val headPitch = ((noseY - (eyeMidY + radiusY * 0.22f)) / max(radiusY, 0.08f)).coerceIn(-1f, 1f)

        // Контур улыбки/губ для локального микроконтраста и мягкой подсветки
        var mouthMinX = 1f
        var mouthMaxX = 0f
        var mouthMinY = 1f
        var mouthMaxY = 0f
        for (index in MOUTH_INDICES) {
            val pt = landmarks[index]
            mouthMinX = min(mouthMinX, pt.x())
            mouthMaxX = max(mouthMaxX, pt.x())
            mouthMinY = min(mouthMinY, pt.y())
            mouthMaxY = max(mouthMaxY, pt.y())
        }
        val mouthCenterX = ((mouthMinX + mouthMaxX) * 0.5f).coerceIn(0f, 1f)
        val mouthCenterY = ((mouthMinY + mouthMaxY) * 0.5f).coerceIn(0f, 1f)
        val mouthRadiusX = ((mouthMaxX - mouthMinX) * 0.62f).coerceIn(0.03f, 0.24f)
        val mouthRadiusY = ((mouthMaxY - mouthMinY) * 0.85f).coerceIn(0.018f, 0.14f)

        val rawMask = FaceRetouchMask(
            isDetected = true,
            centerX = centerX,
            centerY = centerY,
            radiusX = radiusX,
            radiusY = radiusY,
            rotationRadians = rollRadians,
            leftEyeX = leftEyeX,
            leftEyeY = leftEyeY,
            rightEyeX = rightEyeX,
            rightEyeY = rightEyeY,
            eyeRadius = eyeRadius,
            noseX = noseX,
            noseY = noseY,
            noseZ = noseZ,
            headYaw = headYaw,
            headPitch = headPitch,
            mouthCenterX = mouthCenterX,
            mouthCenterY = mouthCenterY,
            mouthRadiusX = mouthRadiusX,
            mouthRadiusY = mouthRadiusY,
            confidence = 1f
        )

        val prev = smoothedMask
        val nextMask = if (!prev.isDetected) {
            rawMask
        } else {
            FaceRetouchMask(
                isDetected = true,
                centerX = lerp(prev.centerX, rawMask.centerX),
                centerY = lerp(prev.centerY, rawMask.centerY),
                radiusX = lerp(prev.radiusX, rawMask.radiusX),
                radiusY = lerp(prev.radiusY, rawMask.radiusY),
                rotationRadians = lerp(prev.rotationRadians, rawMask.rotationRadians),
                leftEyeX = lerp(prev.leftEyeX, rawMask.leftEyeX),
                leftEyeY = lerp(prev.leftEyeY, rawMask.leftEyeY),
                rightEyeX = lerp(prev.rightEyeX, rawMask.rightEyeX),
                rightEyeY = lerp(prev.rightEyeY, rawMask.rightEyeY),
                eyeRadius = lerp(prev.eyeRadius, rawMask.eyeRadius),
                noseX = lerp(prev.noseX, rawMask.noseX),
                noseY = lerp(prev.noseY, rawMask.noseY),
                noseZ = lerp(prev.noseZ, rawMask.noseZ),
                headYaw = lerp(prev.headYaw, rawMask.headYaw),
                headPitch = lerp(prev.headPitch, rawMask.headPitch),
                mouthCenterX = lerp(prev.mouthCenterX, rawMask.mouthCenterX),
                mouthCenterY = lerp(prev.mouthCenterY, rawMask.mouthCenterY),
                mouthRadiusX = lerp(prev.mouthRadiusX, rawMask.mouthRadiusX),
                mouthRadiusY = lerp(prev.mouthRadiusY, rawMask.mouthRadiusY),
                confidence = 1f
            )
        }

        smoothedMask = nextMask
        onMaskUpdated(nextMask)
    }

    private fun lerp(previous: Float, target: Float): Float =
        previous + (target - previous) * SMOOTHING_ALPHA

    fun resetMask() {
        consecutiveMisses = 0
        smoothedMask = FaceRetouchMask.Empty
        onMaskUpdated(FaceRetouchMask.Empty)
    }

    override fun close() {
        isClosed = true
        try {
            faceLandmarker?.close()
        } catch (e: Throwable) {
            Log.w(TAG, "Ошибка закрытия FaceLandmarker: ${e.message}")
        } finally {
            faceLandmarker = null
            isAvailable = false
        }
    }

    companion object {
        private const val TAG = "FaceLandmarkerHelper"
        const val DEFAULT_MODEL_ASSET = "face_landmarker.task"
        private const val SMOOTHING_ALPHA = 0.35f
        private const val MISS_THRESHOLD = 4

        // Индексы овала лица MediaPipe 468-точечной сетки
        private val FACE_OVAL_INDICES = intArrayOf(
            10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
            397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
            172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109
        )

        // Устойчивые ориентиры контура левого и правого глаза
        private val LEFT_EYE_INDICES = intArrayOf(33, 133, 159, 145)
        private val RIGHT_EYE_INDICES = intArrayOf(362, 263, 386, 374)

        // Ориентиры кончика носа и контура губ/улыбки
        private const val NOSE_TIP_INDEX = 1
        private val MOUTH_INDICES = intArrayOf(61, 291, 13, 14, 0, 17, 78, 308)
    }
}
