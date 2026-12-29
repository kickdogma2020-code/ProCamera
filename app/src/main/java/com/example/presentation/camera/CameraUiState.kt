package com.example.presentation.camera

import androidx.compose.ui.geometry.Offset
import com.example.data.filters.FilterLibrary
import com.example.domain.model.CameraAspectRatio
import com.example.domain.model.CameraFilter
import com.example.domain.model.CaptureMode
import com.example.domain.model.CapturedMedia
import com.example.domain.model.FilterCategory
import com.example.domain.model.FlashMode
import com.example.domain.model.RetouchParams

/**
 * Полное состояние экрана камеры и предпросмотра (MVVM).
 */
data class CameraUiState(
    val selectedCategory: FilterCategory = FilterCategory.PORTRAIT_RETOUCH,
    val selectedFilter: CameraFilter = FilterLibrary.defaultFilter,
    val filterIntensity: Float = 1.0f,
    val isShowingOriginal: Boolean = false,
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val isRecording: Boolean = false,
    val recordingDurationSeconds: Long = 0L,
    val isSavingMedia: Boolean = false,
    val isFrontCamera: Boolean = false,
    val flashMode: FlashMode = FlashMode.OFF,
    val hasFlashUnit: Boolean = true,
    val aspectRatio: CameraAspectRatio = CameraAspectRatio.RATIO_4_3,
    val showGrid: Boolean = false,
    val showRetouchPanel: Boolean = false,
    val retouchOverride: RetouchParams? = null,
    val faceDetected: Boolean = false,
    val exposureRange: IntRange = -6..6,
    val exposureIndex: Int = 0,
    val exposureEvStep: Float = 0.33f,
    val focusIndicatorNormalized: Offset? = null,
    val showExposureControl: Boolean = false,
    val focusGeneration: Int = 0,
    val latestMedia: CapturedMedia? = null,
    val previewMedia: CapturedMedia? = null,
    val statusMessage: String? = null,
    val showShutterFlash: Boolean = false
) {
    /**
     * Форматированный таймер видеозаписи в виде 00:00.
     */
    val formattedRecordingTime: String
        get() {
            val minutes = recordingDurationSeconds / 60L
            val seconds = recordingDurationSeconds % 60L
            return "%02d:%02d".format(minutes, seconds)
        }

    /**
     * Активные параметры портретной ретуши: ручные значения или базовый пресет фильтра.
     */
    val effectiveRetouch: RetouchParams
        get() = retouchOverride ?: selectedFilter.params.defaultRetouch

    /**
     * Значение компенсации экспозиции в EV (например, +0.7 EV).
     */
    val formattedExposureEv: String
        get() {
            val ev = exposureIndex * exposureEvStep
            return if (ev >= 0f) "+%.1f EV".format(ev) else "%.1f EV".format(ev)
        }
}
