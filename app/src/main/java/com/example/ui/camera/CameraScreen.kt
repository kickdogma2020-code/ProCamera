package com.example.ui.camera

import android.graphics.SurfaceTexture
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.camera.CameraController
import com.example.camera.VideoRecorderManager
import com.example.data.filters.FilterLibrary
import com.example.domain.model.CaptureMode
import com.example.domain.model.FlashMode
import com.example.graphics.CameraGLRenderer
import com.example.graphics.egl.RecordableEglConfigChooser
import com.example.presentation.camera.CameraViewModel
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioGlassPanel
import com.example.ui.theme.StudioIvory
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioRecordingRed
import com.example.vision.FaceLandmarkerHelper
import kotlin.math.roundToInt

/**
 * Главный экран профессиональной камеры в минималистичном тёмном стиле (Dark Mode).
 * Объединяет OpenGL ES 3.0 GLSurfaceView, CameraX, MediaPipe Face Landmarker,
 * запись видео с живыми фильтрами и всю панель управления.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    hasAudioPermission: Boolean,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var glSurfaceViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }
    var surfaceTextureRef by remember { mutableStateOf<SurfaceTexture?>(null) }

    // Помощник трекинга лица (MediaPipe Face Landmarker)
    val faceLandmarkerHelper = remember {
        FaceLandmarkerHelper(
            context = context,
            onMaskUpdated = { mask ->
                // Обновляем маску лица напрямую в OpenGL-рендерере (будет присвоено ниже через holder)
                activeRendererHolder.renderer?.setFaceRetouchMask(mask)
                mainHandler.post { viewModel.updateFaceDetected(mask.isDetected) }
            },
            onModelUnavailable = { message ->
                mainHandler.post { viewModel.showMessage(message) }
            }
        )
    }

    // Менеджер записи видео MP4 (H.264 + AAC) со входом от OpenGL-рендерера
    val videoRecorder = remember { VideoRecorderManager(context) }

    // Контроллер CameraX
    val cameraController = remember {
        CameraController(
            context = context,
            onAnalyzeFrame = { imageProxy ->
                faceLandmarkerHelper.analyzeImageProxy(imageProxy)
            },
            onCameraStreamConfigured = { displayW, displayH, front, bufferW, bufferH ->
                activeRendererHolder.renderer?.setCameraStreamSize(
                    displayWidth = displayW,
                    displayHeight = displayH,
                    frontCamera = front,
                    bufferWidth = bufferW,
                    bufferHeight = bufferH
                )
            },
            onExposureCapabilitiesChanged = { capabilities ->
                mainHandler.post {
                    viewModel.updateExposureCapabilities(
                        capabilities = capabilities,
                        hasFlashUnit = activeCameraControllerRef.controller?.hasFlashUnit() == true
                    )
                }
            },
            onError = { message ->
                mainHandler.post { viewModel.showMessage(message) }
            }
        ).also { activeCameraControllerRef.controller = it }
    }

    // OpenGL ES 3.0 рендерер с поддержкой вывода одновременно на экран и в видеокодек
    val glRenderer = remember {
        CameraGLRenderer(
            onRequestRender = {
                glSurfaceViewRef?.requestRender()
            },
            onSurfaceTextureReady = { texture ->
                surfaceTextureRef = texture
                mainHandler.post {
                    cameraController.bindCamera(
                        lifecycleOwner = lifecycleOwner,
                        surfaceTexture = texture,
                        isFrontCamera = viewModel.uiState.value.isFrontCamera,
                        aspectRatio = viewModel.uiState.value.aspectRatio,
                        flashMode = viewModel.uiState.value.flashMode
                    )
                }
            }
        ).also { activeRendererHolder.renderer = it }
    }

    // Синхронизация параметров фильтра, интенсивности, ретуши и режима «До / После» с OpenGL-шейдером
    LaunchedEffect(state.selectedFilter) {
        glRenderer.setFilter(state.selectedFilter)
    }
    LaunchedEffect(state.filterIntensity) {
        glRenderer.setFilterIntensity(state.filterIntensity)
    }
    LaunchedEffect(state.isShowingOriginal) {
        glRenderer.setShowOriginal(state.isShowingOriginal)
    }
    LaunchedEffect(state.retouchOverride) {
        glRenderer.setRetouchParams(state.retouchOverride)
    }
    LaunchedEffect(state.isFrontCamera) {
        faceLandmarkerHelper.setFrontCamera(state.isFrontCamera)
        if (surfaceTextureRef != null) {
            cameraController.switchCamera(state.isFrontCamera)
        }
    }
    LaunchedEffect(state.aspectRatio) {
        if (surfaceTextureRef != null) {
            cameraController.setAspectRatio(state.aspectRatio)
        }
    }
    LaunchedEffect(state.flashMode) {
        cameraController.applyFlashMode(state.flashMode)
    }
    LaunchedEffect(state.exposureIndex) {
        cameraController.setExposureCompensationIndex(state.exposureIndex)
    }

    // Закрытие панели ретуши системной кнопкой Назад
    BackHandler(enabled = state.showRetouchPanel) {
        viewModel.closeRetouchPanel()
    }

    // Управление жизненным циклом GLSurfaceView и освобождение ресурсов
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    if (viewModel.uiState.value.isRecording) {
                        glRenderer.stopVideoRecording()
                        videoRecorder.stopRecording().onSuccess { videoFile ->
                            viewModel.saveRecordedVideo(videoFile)
                        }
                        viewModel.onRecordingStopped()
                    }
                    glSurfaceViewRef?.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (viewModel.uiState.value.isRecording) {
                glRenderer.stopVideoRecording()
                videoRecorder.release()
                viewModel.onRecordingStopped()
            } else {
                videoRecorder.release()
            }
            cameraController.release()
            faceLandmarkerHelper.close()
            glSurfaceViewRef?.queueEvent { glRenderer.release() }
            activeRendererHolder.renderer = null
            activeCameraControllerRef.controller = null
        }
    }

    val onShutterAction = {
        if (state.captureMode == CaptureMode.PHOTO) {
            viewModel.triggerShutterFlash()
            val needsTempFlash = state.flashMode == FlashMode.ON && !state.isFrontCamera
            if (needsTempFlash) {
                cameraController.setTemporaryFlash(true)
            }
            glRenderer.capturePhotoFrame { bitmap ->
                mainHandler.post {
                    if (needsTempFlash) {
                        cameraController.applyFlashMode(state.flashMode)
                    }
                    if (bitmap != null) {
                        viewModel.saveCapturedPhoto(bitmap)
                    } else {
                        viewModel.showMessage("Не удалось сохранить кадр с камеры")
                    }
                }
            }
        } else {
            if (!state.isRecording) {
                val (videoW, videoH) = when (state.aspectRatio) {
                    com.example.domain.model.CameraAspectRatio.FULL,
                    com.example.domain.model.CameraAspectRatio.RATIO_16_9 -> 1080 to 1920
                    com.example.domain.model.CameraAspectRatio.RATIO_4_3 -> 1080 to 1440
                    com.example.domain.model.CameraAspectRatio.RATIO_1_1 -> 1080 to 1080
                }
                videoRecorder.startRecording(
                    width = videoW,
                    height = videoH,
                    includeAudio = hasAudioPermission
                ).fold(
                    onSuccess = { encoderSurface ->
                        glRenderer.startVideoRecording(
                            encoderSurface = encoderSurface,
                            videoWidth = videoW,
                            videoHeight = videoH,
                            mirrorForFrontCamera = true
                        )
                        viewModel.onRecordingStarted()
                    },
                    onFailure = { error ->
                        viewModel.showMessage("Не удалось начать запись: ${error.message ?: "ошибка кодека"}")
                    }
                )
            } else {
                glRenderer.stopVideoRecording()
                viewModel.onRecordingStopped()
                videoRecorder.stopRecording().fold(
                    onSuccess = { videoFile ->
                        viewModel.saveRecordedVideo(videoFile)
                    },
                    onFailure = { error ->
                        viewModel.showMessage("Ошибка записи видео: ${error.message ?: "файл повреждён"}")
                    }
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
    ) {
        // 1. Полноэкранный OpenGL ES 3.0 предпросмотр с точным соотношением сторон
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioObsidian),
            contentAlignment = Alignment.Center
        ) {
            val isFullScreen = state.aspectRatio == com.example.domain.model.CameraAspectRatio.FULL
            val previewAspect = state.aspectRatio.portraitRatio.let { portraitRatio ->
                // height / width -> в Compose aspectRatio(ratio = width / height)
                1f / portraitRatio
            }

            val previewContainerModifier = if (isFullScreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(previewAspect)
                    .clip(
                        RoundedCornerShape(
                            if (state.aspectRatio == com.example.domain.model.CameraAspectRatio.RATIO_16_9) 0.dp else 18.dp
                        )
                    )
            }

            BoxWithConstraints(
                modifier = previewContainerModifier
                    .pointerInput(Unit) {
                        detectTapGestures { tapOffset ->
                            val normX = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val normY = (tapOffset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            cameraController.focusAt(normX, normY)
                            viewModel.onTapFocus(Offset(normX, normY))
                        }
                    }
            ) {
                val frameWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                val frameHeightPx = with(LocalDensity.current) { maxHeight.toPx() }

                AndroidView(
                    factory = { ctx ->
                        GLSurfaceView(ctx).apply {
                            setEGLContextClientVersion(3)
                            setEGLConfigChooser(RecordableEglConfigChooser())
                            preserveEGLContextOnPause = true
                            setRenderer(glRenderer)
                            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                            glSurfaceViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Сетка 3x3
                AnimatedVisibility(
                    visible = state.showGrid,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    CompositionGridOverlay()
                }

                // Индикатор тап-фокуса и вертикальный ползунок ручной экспозиции
                val focusNorm = state.focusIndicatorNormalized
                if (focusNorm != null) {
                    val reticleSizePx = with(LocalDensity.current) { 72.dp.toPx() }
                    val xPx = (focusNorm.x * frameWidthPx - reticleSizePx / 2f)
                        .roundToInt()
                        .coerceIn(0, (frameWidthPx - reticleSizePx).coerceAtLeast(0f).roundToInt())
                    val yPx = (focusNorm.y * frameHeightPx - reticleSizePx / 2f)
                        .roundToInt()
                        .coerceIn(0, (frameHeightPx - reticleSizePx).coerceAtLeast(0f).roundToInt())

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .size(72.dp)
                            .border(1.8.dp, StudioAmber, RoundedCornerShape(10.dp))
                    )

                    if (state.showExposureControl) {
                        val sliderOffsetX = if (focusNorm.x > 0.72f) {
                            (xPx - with(LocalDensity.current) { 46.dp.toPx() }).roundToInt()
                        } else {
                            (xPx + reticleSizePx + with(LocalDensity.current) { 8.dp.toPx() }).roundToInt()
                        }

                        Column(
                            modifier = Modifier
                                .offset { IntOffset(sliderOffsetX.coerceAtLeast(8), (yPx - 36).coerceAtLeast(8)) }
                                .width(40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(StudioGlassPanel)
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WbSunny,
                                contentDescription = "Экспозиция",
                                tint = StudioAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Slider(
                                value = state.exposureIndex.toFloat(),
                                onValueChange = { viewModel.setExposureIndex(it.roundToInt()) },
                                valueRange = state.exposureRange.first.toFloat()..state.exposureRange.last.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = StudioAmber,
                                    activeTrackColor = StudioAmber,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier
                                    .width(120.dp)
                                    .graphicsLayer {
                                        rotationZ = 270f
                                        transformOrigin = TransformOrigin.Center
                                    }
                                    .testTag("exposure_slider")
                            )
                            Text(
                                text = state.formattedExposureEv.replace(" EV", ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioAmber
                            )
                        }
                    }
                }

                // Мгновенная вспышка экрана при нажатии затвора
                AnimatedVisibility(
                    visible = state.showShutterFlash,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.65f))
                    )
                }
            }
        }

        // 2. Мягкий верхний градиент для идеальной читаемости иконок
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                )
        )

        // 3. Мягкий нижний градиент для чёткой читаемости категорий, фильтров и кнопки затвора
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.32f to Color.Black.copy(alpha = 0.58f),
                        0.68f to Color.Black.copy(alpha = 0.86f),
                        1.0f to StudioObsidian.copy(alpha = 0.96f)
                    )
                )
        )

        // 4. Верхняя панель: Вспышка/фонарик, соотношение сторон, сетка, ретушь и таймер записи
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { viewModel.cycleFlashMode() },
                    enabled = state.hasFlashUnit && !state.isFrontCamera,
                    modifier = Modifier.testTag("flash_mode_button")
                ) {
                    val icon = when (state.flashMode) {
                        FlashMode.OFF -> Icons.Rounded.FlashOff
                        FlashMode.AUTO -> Icons.Rounded.FlashAuto
                        FlashMode.ON -> Icons.Rounded.FlashOn
                        FlashMode.TORCH -> Icons.Rounded.FlashlightOn
                    }
                    val active = state.flashMode != FlashMode.OFF && state.hasFlashUnit && !state.isFrontCamera
                    Icon(
                        imageVector = icon,
                        contentDescription = "Вспышка: ${state.flashMode.labelRu}",
                        tint = if (active) StudioAmber else StudioIvory.copy(alpha = if (state.hasFlashUnit && !state.isFrontCamera) 1f else 0.35f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Соотношение сторон (4:3, 16:9, 1:1)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(StudioGlassPanel)
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                        .clickable(enabled = !state.isRecording) { viewModel.cycleAspectRatio() }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("aspect_ratio_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.aspectRatio.labelRu,
                        style = MaterialTheme.typography.labelLarge,
                        color = StudioIvory
                    )
                }

                // Сетка 3x3
                IconButton(
                    onClick = { viewModel.toggleGrid() },
                    modifier = Modifier.testTag("grid_toggle_button")
                ) {
                    Icon(
                        imageVector = if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                        contentDescription = "Сетка 3x3",
                        tint = if (state.showGrid) StudioAmber else StudioIvory,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Панель портретной ретуши + индикатор найденного лица
                IconButton(
                    onClick = { viewModel.toggleRetouchPanel() },
                    modifier = Modifier.testTag("retouch_toggle_button")
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Портретная ретушь",
                            tint = if (state.showRetouchPanel) StudioAmber else StudioIvory,
                            modifier = Modifier.size(24.dp)
                        )
                        if (state.faceDetected) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(StudioEmerald)
                                    .align(Alignment.TopEnd)
                            )
                        }
                    }
                }
            }

            // Индикатор активной видеозаписи (красная точка + 00:00)
            AnimatedVisibility(
                visible = state.isRecording,
                enter = fadeIn() + slideInVertically(),
                exit = fadeOut() + slideOutVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = StudioRecordingRed.copy(alpha = 0.92f),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                        Text(
                            text = state.formattedRecordingTime,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier.testTag("recording_timer_text")
                        )
                    }
                }
            }

            // Системное уведомление о сохранении / статусе
            AnimatedVisibility(
                visible = state.statusMessage != null && !state.isRecording,
                enter = fadeIn() + slideInVertically(),
                exit = fadeOut() + slideOutVertically()
            ) {
                state.statusMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = StudioGlassPanel,
                        border = androidx.compose.foundation.BorderStroke(1.dp, StudioAmber.copy(alpha = 0.45f)),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioIvory,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // 5. Нижняя зона управления: «До / После», интенсивность, панель ретуши, 18 фильтров, док затвора
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Панель портретной ретуши (если раскрыта)
            AnimatedVisibility(
                visible = state.showRetouchPanel,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                PortraitRetouchPanel(
                    retouch = state.effectiveRetouch,
                    faceDetected = state.faceDetected,
                    onSkinSmoothingChange = viewModel::updateSkinSmoothing,
                    onEyeBrighteningChange = viewModel::updateEyeBrightening,
                    onSkinToneWarmthChange = viewModel::updateSkinToneWarmth,
                    onReset = viewModel::resetRetouchToPreset,
                    onClose = viewModel::closeRetouchPanel,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Ряд: кнопка «До / После» + слайдер интенсивности фильтра (0%–100%)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BeforeAfterHoldButton(
                    isShowingOriginal = state.isShowingOriginal,
                    onHoldChange = viewModel::setShowingOriginal
                )

                val isOriginalSelected = state.selectedFilter.id == FilterLibrary.defaultFilter.id
                if (!isOriginalSelected) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(StudioGlassPanel)
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Slider(
                            value = state.filterIntensity,
                            onValueChange = viewModel::setFilterIntensity,
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .testTag("filter_intensity_slider"),
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(StudioAmber)
                                        .border(2.dp, StudioObsidian, CircleShape)
                                )
                            },
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier = Modifier.height(4.dp),
                                    thumbTrackGapSize = 0.dp,
                                    colors = SliderDefaults.colors(
                                        activeTrackColor = StudioAmber,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    )
                                )
                            }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${(state.filterIntensity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                            modifier = Modifier.width(34.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Переключатель 4 категорий + карусель всех 18 фильтров
            FilterBrowserPanel(
                categories = FilterLibrary.categoryOrder,
                selectedCategory = state.selectedCategory,
                filters = remember(state.selectedCategory) { FilterLibrary.byCategory(state.selectedCategory) },
                selectedFilter = state.selectedFilter,
                onSelectCategory = viewModel::selectCategory,
                onSelectFilter = viewModel::selectFilter
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Переключатель режимов «Фото» / «Видео»
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = mode == state.captureMode
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = !state.isRecording) { viewModel.setCaptureMode(mode) }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = mode.labelRu.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) StudioAmber else Color.White.copy(alpha = 0.65f)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .size(if (selected) 5.dp else 0.dp)
                                    .clip(CircleShape)
                                    .background(StudioAmber)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Док: Миниатюра | Затвор | Смена камеры
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LatestMediaThumbnail(
                    media = state.latestMedia,
                    onClick = { viewModel.openPreview(state.latestMedia) }
                )

                Box(contentAlignment = Alignment.Center) {
                    ShutterButton(
                        captureMode = state.captureMode,
                        isRecording = state.isRecording,
                        enabled = !state.isSavingMedia,
                        onClick = onShutterAction
                    )
                    if (state.isSavingMedia) {
                        CircularProgressIndicator(
                            color = StudioAmber,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(86.dp)
                        )
                    }
                }

                CameraSwitchButton(
                    isFrontCamera = state.isFrontCamera,
                    enabled = !state.isRecording,
                    onClick = viewModel::toggleCameraLens
                )
            }
        }
    }
}

private object activeRendererHolder {
    @Volatile
    var renderer: CameraGLRenderer? = null
}

private object activeCameraControllerRef {
    @Volatile
    var controller: CameraController? = null
}
