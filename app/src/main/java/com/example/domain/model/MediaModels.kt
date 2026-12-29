package com.example.domain.model

import android.net.Uri

/**
 * Режим съёмки камеры.
 */
enum class CaptureMode(val labelRu: String) {
    PHOTO("Фото"),
    VIDEO("Видео")
}

/**
 * Режим работы вспышки / фонарика.
 */
enum class FlashMode(val labelRu: String) {
    OFF("Выкл"),
    AUTO("Авто"),
    ON("Вкл"),
    TORCH("Фонарик")
}

/**
 * Поддерживаемые соотношения сторон кадра.
 */
enum class CameraAspectRatio(
    val labelRu: String,
    val widthRatio: Int,
    val heightRatio: Int
) {
    FULL("Полный", 9, 20),
    RATIO_4_3("4:3", 4, 3),
    RATIO_16_9("16:9", 16, 9),
    RATIO_1_1("1:1", 1, 1);

    fun next(): CameraAspectRatio = when (this) {
        FULL -> RATIO_16_9
        RATIO_16_9 -> RATIO_4_3
        RATIO_4_3 -> RATIO_1_1
        RATIO_1_1 -> FULL
    }

    /**
     * Портретное отношение ширины к высоте (W / H) для вертикальной съёмки.
     */
    val portraitRatio: Float
        get() = heightRatio.toFloat() / widthRatio.toFloat()
}

/**
 * Метаданные сохранённого фото или видеофайла в галерее MediaStore.
 */
data class CapturedMedia(
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val timestampMs: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0
)

/**
 * Результат завершения видеозаписи до/после публикации в MediaStore.
 */
data class VideoRecordingOutput(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int
)
