package com.example.data.repository

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.domain.model.CapturedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Репозиторий сохранения и управления фото/видео в стандартной галерее Android через MediaStore API.
 * Не требует устаревших разрешений памяти (READ_EXTERNAL_STORAGE / WRITE_EXTERNAL_STORAGE / READ_MEDIA_*).
 *
 * - Фото: JPEG (качество 98%), папка Pictures/ProCamera
 * - Видео: MP4 (H.264 + AAC), папка Movies/ProCamera
 */
class MediaStoreRepository(context: Context) {

    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver

    /**
     * Сохраняет готовый Bitmap (с применённым фильтром и ретушью) в Pictures/ProCamera в формате JPEG 98%.
     * При необходимости дополнительно поворачивает или зеркалит изображение.
     */
    suspend fun savePhoto(
        bitmap: Bitmap,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false
    ): Result<CapturedMedia> = withContext(Dispatchers.IO) {
        val timestampMs = System.currentTimeMillis()
        val displayName = "IMG_${formatTimestamp(timestampMs)}.jpg"

        val finalBitmap = transformBitmapIfNeeded(bitmap, rotationDegrees, mirrorHorizontal)

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, timestampMs)
            put(MediaStore.Images.Media.DATE_ADDED, timestampMs / 1000L)
            put(MediaStore.Images.Media.WIDTH, finalBitmap.width)
            put(MediaStore.Images.Media.HEIGHT, finalBitmap.height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$APP_FOLDER")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        var insertedUri: Uri? = null
        try {
            val uri = contentResolver.insert(collection, values)
                ?: throw IOException("Не удалось создать запись фото в MediaStore")
            insertedUri = uri

            contentResolver.openOutputStream(uri)?.use { outputStream ->
                val ok = finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, outputStream)
                if (!ok) {
                    throw IOException("Не удалось сжать изображение в JPEG")
                }
            } ?: throw IOException("Не удалось открыть поток записи для фото")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                contentResolver.update(uri, finalizeValues, null, null)
            }

            Result.success(
                CapturedMedia(
                    uri = uri,
                    displayName = displayName,
                    isVideo = false,
                    timestampMs = timestampMs,
                    width = finalBitmap.width,
                    height = finalBitmap.height
                )
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Ошибка сохранения фото в MediaStore", e)
            insertedUri?.let { safeDelete(it) }
            Result.failure(e)
        } finally {
            if (finalBitmap !== bitmap && !finalBitmap.isRecycled) {
                finalBitmap.recycle()
            }
        }
    }

    /**
     * Переносит готовый MP4-файл из кэша в папку Movies/ProCamera галереи Android.
     */
    suspend fun saveVideoFile(
        tempMp4File: File,
        durationMs: Long,
        width: Int,
        height: Int
    ): Result<CapturedMedia> = withContext(Dispatchers.IO) {
        if (!tempMp4File.exists() || tempMp4File.length() == 0L) {
            return@withContext Result.failure(IOException("Записанный видеофайл пуст или отсутствует"))
        }

        val timestampMs = System.currentTimeMillis()
        val displayName = "VID_${formatTimestamp(timestampMs)}.mp4"

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.DATE_TAKEN, timestampMs)
            put(MediaStore.Video.Media.DATE_ADDED, timestampMs / 1000L)
            put(MediaStore.Video.Media.DURATION, durationMs)
            put(MediaStore.Video.Media.WIDTH, width)
            put(MediaStore.Video.Media.HEIGHT, height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$APP_FOLDER")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        var insertedUri: Uri? = null
        try {
            val uri = contentResolver.insert(collection, values)
                ?: throw IOException("Не удалось создать запись видео в MediaStore")
            insertedUri = uri

            contentResolver.openOutputStream(uri)?.use { output ->
                FileInputStream(tempMp4File).use { input ->
                    input.copyTo(output, bufferSize = COPY_BUFFER_BYTES)
                }
            } ?: throw IOException("Не удалось открыть поток записи для видео")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                contentResolver.update(uri, finalizeValues, null, null)
            }

            Result.success(
                CapturedMedia(
                    uri = uri,
                    displayName = displayName,
                    isVideo = true,
                    timestampMs = timestampMs,
                    durationMs = durationMs,
                    width = width,
                    height = height
                )
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Ошибка сохранения видео в MediaStore", e)
            insertedUri?.let { safeDelete(it) }
            Result.failure(e)
        } finally {
            if (tempMp4File.exists()) {
                tempMp4File.delete()
            }
        }
    }

    /**
     * Загружает последний снятый приложением файл из Pictures/ProCamera или Movies/ProCamera.
     */
    suspend fun loadLatestCapturedMedia(): CapturedMedia? = withContext(Dispatchers.IO) {
        val latestPhoto = queryLatestFromCollection(
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = false,
            relativeFolder = "${Environment.DIRECTORY_PICTURES}/$APP_FOLDER"
        )
        val latestVideo = queryLatestFromCollection(
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = true,
            relativeFolder = "${Environment.DIRECTORY_MOVIES}/$APP_FOLDER"
        )

        listOfNotNull(latestPhoto, latestVideo).maxByOrNull { it.timestampMs }
    }

    /**
     * Удаляет фото или видео из галереи по Uri.
     */
    suspend fun deleteMedia(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        safeDelete(uri) > 0
    }

    private fun queryLatestFromCollection(
        collection: Uri,
        isVideo: Boolean,
        relativeFolder: String
    ): CapturedMedia? {
        return try {
            val projection = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.DATE_ADDED)
                add(MediaStore.MediaColumns.WIDTH)
                add(MediaStore.MediaColumns.HEIGHT)
                if (isVideo) {
                    add(MediaStore.Video.VideoColumns.DURATION)
                }
            }.toTypedArray()

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            } else {
                null
            }
            val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("$relativeFolder%")
            } else {
                null
            }

            contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: ""
                val dateAddedSec = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED))
                val width = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH))
                val height = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT))
                val durationMs = if (isVideo) {
                    cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.VideoColumns.DURATION))
                } else {
                    0L
                }
                CapturedMedia(
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = name,
                    isVideo = isVideo,
                    timestampMs = dateAddedSec * 1000L,
                    durationMs = durationMs,
                    width = width,
                    height = height
                )
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Не удалось получить последний файл из MediaStore: ${e.message}")
            null
        }
    }

    private fun safeDelete(uri: Uri): Int {
        return try {
            contentResolver.delete(uri, null, null)
        } catch (e: Throwable) {
            Log.w(TAG, "Не удалось удалить медиафайл $uri: ${e.message}")
            0
        }
    }

    private fun transformBitmapIfNeeded(
        source: Bitmap,
        rotationDegrees: Int,
        mirrorHorizontal: Boolean
    ): Bitmap {
        if (rotationDegrees == 0 && !mirrorHorizontal) return source
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun formatTimestamp(timestampMs: Long): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timestampMs))

    companion object {
        private const val TAG = "MediaStoreRepository"
        private const val APP_FOLDER = "ProCamera"
        private const val JPEG_QUALITY = 98
        private const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
