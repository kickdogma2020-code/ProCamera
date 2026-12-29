package com.example.presentation.camera

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.ExposureCapabilities
import com.example.camera.RecordedVideoFile
import com.example.data.filters.FilterLibrary
import com.example.data.repository.MediaStoreRepository
import com.example.domain.model.CameraAspectRatio
import com.example.domain.model.CameraFilter
import com.example.domain.model.CaptureMode
import com.example.domain.model.CapturedMedia
import com.example.domain.model.FilterCategory
import com.example.domain.model.FlashMode
import com.example.domain.model.RetouchParams
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel главного экрана камеры и экрана предпросмотра (MVVM).
 * Управляет состоянием фильтров, ретуши, режимом «Фото / Видео», таймером записи,
 * сеткой 3x3, вспышкой, экспозицией и сохранением/удалением медиафайлов через MediaStoreRepository.
 */
class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val mediaStoreRepository = MediaStoreRepository(application)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var focusHideJob: Job? = null
    private var messageClearJob: Job? = null
    private var shutterFlashJob: Job? = null

    init {
        refreshLatestMedia()
    }

    fun refreshLatestMedia() {
        viewModelScope.launch {
            val latest = mediaStoreRepository.loadLatestCapturedMedia()
            _uiState.update { it.copy(latestMedia = latest) }
        }
    }

    fun selectCategory(category: FilterCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectFilter(filter: CameraFilter) {
        _uiState.update { state ->
            val defaultIntensity = if (filter.id == FilterLibrary.defaultFilter.id) 1.0f else 0.85f
            state.copy(
                selectedCategory = filter.category,
                selectedFilter = filter,
                filterIntensity = if (state.selectedFilter.id == filter.id) state.filterIntensity else defaultIntensity
            )
        }
    }

    fun setFilterIntensity(intensity: Float) {
        _uiState.update { it.copy(filterIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun setShowingOriginal(showing: Boolean) {
        _uiState.update { it.copy(isShowingOriginal = showing) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (_uiState.value.isRecording) return
        _uiState.update { state ->
            val adjustedFlash = when {
                mode == CaptureMode.VIDEO && state.flashMode == FlashMode.AUTO -> FlashMode.OFF
                mode == CaptureMode.VIDEO && state.flashMode == FlashMode.ON -> FlashMode.TORCH
                mode == CaptureMode.PHOTO && state.flashMode == FlashMode.TORCH -> FlashMode.ON
                else -> state.flashMode
            }
            state.copy(
                captureMode = mode,
                flashMode = adjustedFlash
            )
        }
    }

    fun cycleFlashMode() {
        _uiState.update { state ->
            val nextMode = if (state.captureMode == CaptureMode.VIDEO) {
                if (state.flashMode == FlashMode.TORCH) FlashMode.OFF else FlashMode.TORCH
            } else {
                when (state.flashMode) {
                    FlashMode.OFF -> FlashMode.AUTO
                    FlashMode.AUTO -> FlashMode.ON
                    FlashMode.ON, FlashMode.TORCH -> FlashMode.OFF
                }
            }
            state.copy(flashMode = nextMode)
        }
    }

    fun cycleAspectRatio() {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(aspectRatio = it.aspectRatio.next()) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleRetouchPanel() {
        _uiState.update { it.copy(showRetouchPanel = !it.showRetouchPanel) }
    }

    fun closeRetouchPanel() {
        _uiState.update { it.copy(showRetouchPanel = false) }
    }

    fun updateSkinSmoothing(value: Float) {
        _uiState.update { state ->
            val current = state.effectiveRetouch
            state.copy(retouchOverride = current.copy(skinSmoothing = value.coerceIn(0f, 1f)))
        }
    }

    fun updateEyeBrightening(value: Float) {
        _uiState.update { state ->
            val current = state.effectiveRetouch
            state.copy(retouchOverride = current.copy(eyeBrightening = value.coerceIn(0f, 1f)))
        }
    }

    fun updateSkinToneWarmth(value: Float) {
        _uiState.update { state ->
            val current = state.effectiveRetouch
            state.copy(retouchOverride = current.copy(skinToneWarmth = value.coerceIn(0f, 1f)))
        }
    }

    fun resetRetouchToPreset() {
        _uiState.update { it.copy(retouchOverride = null) }
    }

    fun toggleCameraLens() {
        if (_uiState.value.isRecording) return
        _uiState.update {
            it.copy(
                isFrontCamera = !it.isFrontCamera,
                focusIndicatorNormalized = null,
                showExposureControl = false
            )
        }
    }

    fun updateFaceDetected(detected: Boolean) {
        if (_uiState.value.faceDetected != detected) {
            _uiState.update { it.copy(faceDetected = detected) }
        }
    }

    fun updateExposureCapabilities(capabilities: ExposureCapabilities, hasFlashUnit: Boolean) {
        _uiState.update {
            it.copy(
                exposureRange = capabilities.range,
                exposureEvStep = capabilities.stepEv,
                exposureIndex = capabilities.currentIndex,
                hasFlashUnit = hasFlashUnit
            )
        }
    }

    fun setExposureIndex(index: Int) {
        val range = _uiState.value.exposureRange
        val clamped = index.coerceIn(range.first, range.last)
        _uiState.update { it.copy(exposureIndex = clamped) }
        scheduleFocusOverlayDismiss()
    }

    fun onTapFocus(normalizedOffset: Offset) {
        _uiState.update { state ->
            state.copy(
                focusIndicatorNormalized = normalizedOffset,
                showExposureControl = state.exposureRange.first < state.exposureRange.last,
                focusGeneration = state.focusGeneration + 1
            )
        }
        scheduleFocusOverlayDismiss()
    }

    private fun scheduleFocusOverlayDismiss() {
        focusHideJob?.cancel()
        focusHideJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update {
                it.copy(
                    focusIndicatorNormalized = null,
                    showExposureControl = false
                )
            }
        }
    }

    fun onRecordingStarted() {
        timerJob?.cancel()
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingDurationSeconds = 0L,
                showRetouchPanel = false
            )
        }
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { state ->
                    if (state.isRecording) {
                        state.copy(recordingDurationSeconds = state.recordingDurationSeconds + 1L)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun onRecordingStopped() {
        timerJob?.cancel()
        timerJob = null
        _uiState.update { it.copy(isRecording = false) }
    }

    fun triggerShutterFlash() {
        shutterFlashJob?.cancel()
        _uiState.update { it.copy(showShutterFlash = true) }
        shutterFlashJob = viewModelScope.launch {
            delay(110L)
            _uiState.update { it.copy(showShutterFlash = false) }
        }
    }

    fun saveCapturedPhoto(bitmap: Bitmap) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingMedia = true) }
            val result = mediaStoreRepository.savePhoto(
                bitmap = bitmap,
                rotationDegrees = 0,
                mirrorHorizontal = false
            )
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            result.fold(
                onSuccess = { media ->
                    _uiState.update { it.copy(isSavingMedia = false, latestMedia = media) }
                    showMessage("Фото сохранено в Pictures/ProCamera")
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isSavingMedia = false) }
                    showMessage("Ошибка сохранения фото: ${error.message ?: "неизвестная ошибка"}")
                }
            )
        }
    }

    fun saveRecordedVideo(videoFile: RecordedVideoFile) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingMedia = true) }
            val result = mediaStoreRepository.saveVideoFile(
                tempMp4File = videoFile.file,
                durationMs = videoFile.durationMs,
                width = videoFile.width,
                height = videoFile.height
            )
            result.fold(
                onSuccess = { media ->
                    _uiState.update {
                        it.copy(
                            isSavingMedia = false,
                            latestMedia = media,
                            recordingDurationSeconds = 0L
                        )
                    }
                    showMessage("Видео сохранено в Movies/ProCamera")
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isSavingMedia = false, recordingDurationSeconds = 0L) }
                    showMessage("Ошибка сохранения видео: ${error.message ?: "неизвестная ошибка"}")
                }
            )
        }
    }

    fun openPreview(media: CapturedMedia?) {
        val target = media ?: _uiState.value.latestMedia ?: return
        _uiState.update { it.copy(previewMedia = target, showRetouchPanel = false) }
    }

    fun closePreview() {
        _uiState.update { it.copy(previewMedia = null) }
    }

    fun deleteMedia(media: CapturedMedia) {
        viewModelScope.launch {
            val deleted = mediaStoreRepository.deleteMedia(media.uri)
            if (deleted) {
                val nextLatest = mediaStoreRepository.loadLatestCapturedMedia()
                _uiState.update { state ->
                    state.copy(
                        latestMedia = nextLatest,
                        previewMedia = if (state.previewMedia?.uri == media.uri) null else state.previewMedia
                    )
                }
                showMessage("Файл удалён")
            } else {
                showMessage("Не удалось удалить файл")
            }
        }
    }

    fun showMessage(message: String) {
        messageClearJob?.cancel()
        _uiState.update { it.copy(statusMessage = message) }
        messageClearJob = viewModelScope.launch {
            delay(2800L)
            _uiState.update { it.copy(statusMessage = null) }
        }
    }

    fun clearMessage() {
        messageClearJob?.cancel()
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        timerJob?.cancel()
        focusHideJob?.cancel()
        messageClearJob?.cancel()
        shutterFlashJob?.cancel()
        super.onCleared()
    }
}
