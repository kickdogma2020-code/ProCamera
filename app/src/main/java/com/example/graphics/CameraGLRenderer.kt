package com.example.graphics

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.example.data.filters.FilterLibrary
import com.example.domain.model.CameraFilter
import com.example.domain.model.FaceRetouchMask
import com.example.domain.model.RetouchParams
import com.example.graphics.egl.EncoderEglSurface
import com.example.graphics.egl.ShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

/**
 * Основной EGL / OpenGL ES 3.0 рендерер камеры с поддержкой:
 * 1. Приёма кадров с CameraX через SurfaceTexture (OES-текстура).
 * 2. Одновременного вывода обработанного кадра на две поверхности:
 *    - экран предпросмотра (GLSurfaceView);
 *    - входной Surface видеокодека (MediaCodec / MediaRecorder) с точными таймстемпами.
 * 3. Живой цветокоррекции (18 пресетов) и портретной ретуши по маске лица.
 * 4. Мгновенного переключения «До / После» и плавного слайдера интенсивности.
 * 5. Захвата готового снимка с применённым фильтром и ретушью в Bitmap.
 */
class CameraGLRenderer(
    private val onRequestRender: () -> Unit,
    private val onSurfaceTextureReady: (SurfaceTexture) -> Unit
) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    private val stateLock = Any()

    // Геометрия полноэкранного квада (VAO + VBO)
    private var vaoId: Int = 0
    private var vertexVboId: Int = 0
    private var texCoordVboId: Int = 0

    // Шейдер и входная OES-текстура от CameraX
    private var shaderProgram: ShaderProgram? = null
    private var cameraTextureId: Int = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var cameraInputSurface: Surface? = null

    // Вторичная EGL-поверхность для записи видео с фильтрами
    private var pendingEncoderRequest: PendingEncoderRequest? = null
    private var encoderSurfaceWrapper: EncoderEglSurface? = null
    @Volatile
    private var isRecordingActive: Boolean = false
    private var firstEncodedTimestampNs: Long = -1L

    // Синхронизация поступления новых кадров с камеры
    private val frameAvailable = AtomicBoolean(false)

    // Буферы матриц трансформации
    private val texMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val previewMvpMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val encoderMvpMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    // Размеры поверхностей и входящего потока CameraX
    @Volatile
    private var viewWidth: Int = 1080
    @Volatile
    private var viewHeight: Int = 1920
    @Volatile
    private var cameraBufferWidth: Int = 1080
    @Volatile
    private var cameraBufferHeight: Int = 1920
    @Volatile
    private var rawBufferWidth: Int = 1920
    @Volatile
    private var rawBufferHeight: Int = 1080
    @Volatile
    private var isFrontCamera: Boolean = false

    // Состояние фильтра и портретной ретуши
    @Volatile
    private var currentFilter: CameraFilter = FilterLibrary.defaultFilter
    @Volatile
    private var filterIntensity: Float = 1.0f
    @Volatile
    private var showOriginal: Boolean = false
    @Volatile
    private var retouchOverride: RetouchParams? = null
    @Volatile
    private var faceRetouchMask: FaceRetouchMask = FaceRetouchMask.Empty
    @Volatile
    private var mirrorRecordedVideo: Boolean = true

    // Запрос на захват одного кадра (фото с живым фильтром)
    private var pendingPhotoCallback: ((Bitmap?) -> Unit)? = null

    // Время запуска рендерера для плавного плёночного зерна
    private val startTimeMs: Long = SystemClock.elapsedRealtime()

    private val vertexBuffer: FloatBuffer = createFloatBuffer(QUAD_VERTICES)
    private val texCoordBuffer: FloatBuffer = createFloatBuffer(QUAD_TEX_COORDS)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 1f)

        releaseGlObjectsOnly()

        shaderProgram = ShaderProgram()
        setupQuadBuffers()
        cameraTextureId = createExternalOesTexture()

        val texture = SurfaceTexture(cameraTextureId).apply {
            setOnFrameAvailableListener(this@CameraGLRenderer)
        }
        surfaceTexture = texture
        cameraInputSurface = Surface(texture)

        recalculateMvpMatrices()
        onSurfaceTextureReady(texture)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = max(width, 1)
        viewHeight = max(height, 1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        recalculateMvpMatrices()
    }

    override fun onDrawFrame(gl: GL10?) {
        val texture = surfaceTexture ?: return
        val program = shaderProgram ?: return

        if (frameAvailable.compareAndSet(true, false)) {
            try {
                texture.updateTexImage()
                texture.getTransformMatrix(texMatrix)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Не удалось обновить кадр SurfaceTexture: ${e.message}")
            }
        }

        // Применяем отложенный запрос запуска/остановки видеозаписи строго в GLThread
        syncEncoderSurfaceState()

        val frameTimestampNs = texture.timestamp.let { ts ->
            if (ts > 0L) ts else SystemClock.elapsedRealtimeNanos()
        }
        val elapsedSeconds = ((SystemClock.elapsedRealtime() - startTimeMs) % 100_000L) / 1000f

        val activeFilter = currentFilter
        val activeIntensity = filterIntensity
        val activeShowOriginal = showOriginal
        val activeRetouch = resolveRetouchParams(activeFilter)
        val activeMask = faceRetouchMask
        val texelW = 1f / max(rawBufferWidth, 1).toFloat()
        val texelH = 1f / max(rawBufferHeight, 1).toFloat()

        // 1. Рендер на экран предпросмотра (GLSurfaceView)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        drawScene(
            program = program,
            mvpMatrix = previewMvpMatrix,
            texelW = texelW,
            texelH = texelH,
            showOriginal = activeShowOriginal,
            intensity = activeIntensity,
            elapsedSeconds = elapsedSeconds,
            filter = activeFilter,
            retouch = activeRetouch,
            mask = activeMask
        )

        // 2. При запросе фото — считываем готовый обработанный кадр с GPU
        val photoCallback = synchronized(stateLock) {
            pendingPhotoCallback.also { pendingPhotoCallback = null }
        }
        if (photoCallback != null) {
            val bitmap = readViewportBitmap(viewWidth, viewHeight)
            photoCallback(bitmap)
        }

        // 3. Одновременный рендер того же кадра во входной Surface видеокодека
        val encoder = encoderSurfaceWrapper
        if (isRecordingActive && encoder != null) {
            if (firstEncodedTimestampNs < 0L) {
                firstEncodedTimestampNs = frameTimestampNs
            }
            val swapped = encoder.renderFrame(frameTimestampNs) {
                GLES30.glViewport(0, 0, encoder.width, encoder.height)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                drawScene(
                    program = program,
                    mvpMatrix = encoderMvpMatrix,
                    texelW = texelW,
                    texelH = texelH,
                    showOriginal = activeShowOriginal,
                    intensity = activeIntensity,
                    elapsedSeconds = elapsedSeconds,
                    filter = activeFilter,
                    retouch = activeRetouch,
                    mask = activeMask
                )
            }
            if (!swapped) {
                Log.w(TAG, "Кадр видеокодека был пропущен при переключении EGL-поверхности")
            }
        }
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        frameAvailable.set(true)
        onRequestRender()
    }

    private fun drawScene(
        program: ShaderProgram,
        mvpMatrix: FloatArray,
        texelW: Float,
        texelH: Float,
        showOriginal: Boolean,
        intensity: Float,
        elapsedSeconds: Float,
        filter: CameraFilter,
        retouch: RetouchParams,
        mask: FaceRetouchMask
    ) {
        program.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)

        program.bindFrameUniforms(
            mvpMatrix = mvpMatrix,
            texMatrix = texMatrix,
            texelWidth = texelW,
            texelHeight = texelH,
            showOriginal = showOriginal,
            filterIntensity = intensity,
            timeSeconds = elapsedSeconds,
            params = filter.params,
            retouch = retouch,
            faceMask = mask
        )

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    /**
     * Подключает входной Surface видеокодека (MediaCodec.createInputSurface() / MediaRecorder.getSurface())
     * для одновременной записи видео с активным фильтром и ретушью.
     */
    fun startVideoRecording(
        encoderSurface: Surface,
        videoWidth: Int,
        videoHeight: Int,
        mirrorForFrontCamera: Boolean = true
    ) {
        synchronized(stateLock) {
            mirrorRecordedVideo = mirrorForFrontCamera
            pendingEncoderRequest = PendingEncoderRequest.Start(
                surface = encoderSurface,
                width = max(videoWidth, 1),
                height = max(videoHeight, 1)
            )
        }
        onRequestRender()
    }

    /**
     * Останавливает дублирование рендера во входной Surface видеокодека.
     */
    fun stopVideoRecording() {
        synchronized(stateLock) {
            pendingEncoderRequest = PendingEncoderRequest.Stop
        }
        onRequestRender()
    }

    private fun syncEncoderSurfaceState() {
        val request = synchronized(stateLock) {
            pendingEncoderRequest.also { pendingEncoderRequest = null }
        } ?: return

        when (request) {
            is PendingEncoderRequest.Start -> {
                encoderSurfaceWrapper?.release()
                encoderSurfaceWrapper = EncoderEglSurface(
                    outputSurface = request.surface,
                    width = request.width,
                    height = request.height
                )
                firstEncodedTimestampNs = -1L
                isRecordingActive = true
                recalculateMvpMatrices()
            }

            PendingEncoderRequest.Stop -> {
                isRecordingActive = false
                firstEncodedTimestampNs = -1L
                encoderSurfaceWrapper?.release()
                encoderSurfaceWrapper = null
            }
        }
    }

    /**
     * Возвращает Surface для привязки к CameraX Preview.
     */
    fun getCameraInputSurface(): Surface? = cameraInputSurface

    /**
     * Обновляет фактический размер отображаемого кадра (после поворота сенсора и cropRect)
     * без перезаписи родного размера буфера SurfaceTexture.
     */
    fun setCameraStreamSize(
        displayWidth: Int,
        displayHeight: Int,
        frontCamera: Boolean,
        bufferWidth: Int = displayWidth,
        bufferHeight: Int = displayHeight
    ) {
        cameraBufferWidth = max(displayWidth, 1)
        cameraBufferHeight = max(displayHeight, 1)
        rawBufferWidth = max(bufferWidth, 1)
        rawBufferHeight = max(bufferHeight, 1)
        isFrontCamera = frontCamera
        recalculateMvpMatrices()
    }

    fun setFilter(filter: CameraFilter) {
        currentFilter = filter
        onRequestRender()
    }

    fun setFilterIntensity(intensity: Float) {
        filterIntensity = intensity.coerceIn(0f, 1f)
        onRequestRender()
    }

    fun setShowOriginal(show: Boolean) {
        showOriginal = show
        onRequestRender()
    }

    /**
     * Устанавливает ручные параметры портретной ретуши.
     * Если передать null — будут использоваться рекомендуемые значения выбранного пресета.
     */
    fun setRetouchParams(params: RetouchParams?) {
        retouchOverride = params?.clamped
        onRequestRender()
    }

    /**
     * Обновляет координаты маски лица от MediaPipe Face Landmarker.
     */
    fun setFaceRetouchMask(mask: FaceRetouchMask) {
        faceRetouchMask = mask
        onRequestRender()
    }

    /**
     * Однократный захват текущего обработанного кадра в Bitmap (для фото с живыми фильтрами).
     */
    fun capturePhotoFrame(onCaptured: (Bitmap?) -> Unit) {
        synchronized(stateLock) {
            pendingPhotoCallback = onCaptured
        }
        onRequestRender()
    }

    private fun resolveRetouchParams(filter: CameraFilter): RetouchParams =
        retouchOverride ?: filter.params.defaultRetouch

    private fun recalculateMvpMatrices() {
        updateCenterCropMatrix(
            target = previewMvpMatrix,
            inputWidth = cameraBufferWidth,
            inputHeight = cameraBufferHeight,
            outputWidth = viewWidth,
            outputHeight = viewHeight,
            mirrorHorizontal = isFrontCamera
        )
        val encoder = encoderSurfaceWrapper
        if (encoder != null) {
            updateCenterCropMatrix(
                target = encoderMvpMatrix,
                inputWidth = cameraBufferWidth,
                inputHeight = cameraBufferHeight,
                outputWidth = encoder.width,
                outputHeight = encoder.height,
                mirrorHorizontal = isFrontCamera && mirrorRecordedVideo
            )
        }
    }

    /**
     * Рассчитывает MVP-матрицу с режимом Center-Crop без искажения пропорций кадра.
     */
    private fun updateCenterCropMatrix(
        target: FloatArray,
        inputWidth: Int,
        inputHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
        mirrorHorizontal: Boolean
    ) {
        Matrix.setIdentityM(target, 0)
        if (inputWidth <= 0 || inputHeight <= 0 || outputWidth <= 0 || outputHeight <= 0) {
            return
        }
        val inputAspect = inputWidth.toFloat() / inputHeight.toFloat()
        val outputAspect = outputWidth.toFloat() / outputHeight.toFloat()

        var scaleX = 1f
        var scaleY = 1f
        if (inputAspect > outputAspect) {
            scaleX = inputAspect / outputAspect
        } else {
            scaleY = outputAspect / inputAspect
        }
        if (mirrorHorizontal) {
            scaleX = -scaleX
        }
        Matrix.scaleM(target, 0, scaleX, scaleY, 1f)
    }

    private fun readViewportBitmap(width: Int, height: Int): Bitmap? {
        return try {
            val buffer = ByteBuffer.allocateDirect(width * height * 4)
                .order(ByteOrder.LITTLE_ENDIAN)
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4)
            GLES30.glReadPixels(
                0,
                0,
                width,
                height,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                buffer
            )
            buffer.rewind()

            val rowBytes = width * 4
            val flipped = ByteBuffer.allocateDirect(rowBytes * height)
            val rowScratch = ByteArray(rowBytes)
            for (row in 0 until height) {
                val srcPos = (height - 1 - row) * rowBytes
                buffer.position(srcPos)
                buffer.get(rowScratch, 0, rowBytes)
                flipped.put(rowScratch)
            }
            flipped.rewind()

            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                bitmap.copyPixelsFromBuffer(flipped)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Ошибка считывания снимка с OpenGL буфера", e)
            null
        }
    }

    private fun setupQuadBuffers() {
        val vaoArray = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArray, 0)
        vaoId = vaoArray[0]

        val vboArray = IntArray(2)
        GLES30.glGenBuffers(2, vboArray, 0)
        vertexVboId = vboArray[0]
        texCoordVboId = vboArray[1]

        GLES30.glBindVertexArray(vaoId)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vertexVboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            QUAD_VERTICES.size * Float.SIZE_BYTES,
            vertexBuffer,
            GLES30.GL_STATIC_DRAW
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, texCoordVboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            QUAD_TEX_COORDS.size * Float.SIZE_BYTES,
            texCoordBuffer,
            GLES30.GL_STATIC_DRAW
        )
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun createExternalOesTexture(): Int {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MAG_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_S,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_T,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        return texId
    }

    /**
     * Полное освобождение OpenGL, EGL и Surface-ресурсов. Вызывать в GLThread при уничтожении view.
     */
    fun release() {
        isRecordingActive = false
        encoderSurfaceWrapper?.release()
        encoderSurfaceWrapper = null
        releaseGlObjectsOnly()
    }

    private fun releaseGlObjectsOnly() {
        cameraInputSurface?.release()
        cameraInputSurface = null

        surfaceTexture?.setOnFrameAvailableListener(null)
        surfaceTexture?.release()
        surfaceTexture = null

        shaderProgram?.release()
        shaderProgram = null

        if (cameraTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(cameraTextureId), 0)
            cameraTextureId = 0
        }
        if (vertexVboId != 0 || texCoordVboId != 0) {
            GLES30.glDeleteBuffers(2, intArrayOf(vertexVboId, texCoordVboId), 0)
            vertexVboId = 0
            texCoordVboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
    }

    private sealed interface PendingEncoderRequest {
        data class Start(
            val surface: Surface,
            val width: Int,
            val height: Int
        ) : PendingEncoderRequest

        data object Stop : PendingEncoderRequest
    }

    companion object {
        private const val TAG = "CameraGLRenderer"

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )

        private val QUAD_TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )

        private fun createFloatBuffer(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(values)
                    position(0)
                }
    }
}
