package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * Результат остановки записи видео — временный файл MP4 для передачи в MediaStoreRepository.
 */
data class RecordedVideoFile(
    val file: File,
    val durationMs: Long,
    val width: Int,
    val height: Int
)

/**
 * Менеджер аппаратной записи видео в формате MP4 (Full HD 1080p, 30/60 FPS,
 * H.264/AVC High Profile 35 Мбит/с + AAC звук с микрофона).
 *
 * Создаёт входной Surface видеокодека (MediaCodec COLOR_FormatSurface), который подключается
 * к CameraGLRenderer. Все живые фильтры, интенсивность, режим «До / После» и портретная ретушь
 * записываются непосредственно в видеофайл в реальном времени и поддерживают переключение прямо
 * во время съёмки.
 */
class VideoRecorderManager(context: Context) {

    private val appContext = context.applicationContext
    private val muxerLock = Any()

    private var outputFile: File? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null

    private var inputSurface: Surface? = null
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    private var muxerStarted: Boolean = false
    private var recordAudioEnabled: Boolean = false

    private var videoWidth: Int = DEFAULT_VIDEO_WIDTH
    private var videoHeight: Int = DEFAULT_VIDEO_HEIGHT
    private var videoFps: Int = DEFAULT_VIDEO_FPS
    private var recordingStartMs: Long = 0L

    private val isRecording = AtomicBoolean(false)
    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null

    private var lastVideoPtsUs: Long = 0L
    private var lastAudioPtsUs: Long = 0L

    /**
     * Запускает энкодеры H.264 (AVCProfileHigh, 35 Мбит/с при 30/60 FPS) и AAC,
     * создаёт входной Surface для CameraGLRenderer.
     *
     * @param fps Целевая частота кадров (поддерживаются 30 и 60 FPS).
     * @return Surface, на который CameraGLRenderer должен дублировать обработанные кадры.
     */
    @SuppressLint("MissingPermission")
    fun startRecording(
        width: Int = DEFAULT_VIDEO_WIDTH,
        height: Int = DEFAULT_VIDEO_HEIGHT,
        includeAudio: Boolean = true,
        fps: Int = DEFAULT_VIDEO_FPS,
        bitrateBps: Int = DEFAULT_VIDEO_BITRATE_BPS
    ): Result<Surface> {
        if (isRecording.get()) {
            return Result.failure(IllegalStateException("Запись видео уже выполняется"))
        }

        // Размеры H.264 должны быть кратны 16 для максимальной совместимости аппаратных кодеков
        videoWidth = alignTo16(width)
        videoHeight = alignTo16(height)
        videoFps = if (fps >= HIGH_VIDEO_FPS) HIGH_VIDEO_FPS else DEFAULT_VIDEO_FPS
        recordAudioEnabled = includeAudio
        val effectiveBitrate = bitrateBps.coerceAtLeast(MIN_SAFE_BITRATE_BPS)

        return try {
            val tempFile = File(appContext.cacheDir, "procam_rec_${System.currentTimeMillis()}.mp4")
            outputFile = tempFile

            // 1. Видеоэнкодер H.264 / AVC (COLOR_FormatSurface, приоритет High Profile 35 Мбит/с)
            val vEncoder = createAndConfigureVideoEncoder(
                width = videoWidth,
                height = videoHeight,
                fps = videoFps,
                bitrateBps = effectiveBitrate
            )
            val surface = vEncoder.createInputSurface()
            vEncoder.start()
            videoEncoder = vEncoder
            inputSurface = surface

            // 2. Аудиоэнкодер AAC + AudioRecord (если выдано разрешение RECORD_AUDIO)
            if (recordAudioEnabled) {
                val minBufSize = AudioRecord.getMinBufferSize(
                    AUDIO_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBufSize <= 0) {
                    Log.w(TAG, "Микрофон недоступен, запись продолжится без звука")
                    recordAudioEnabled = false
                } else {
                    try {
                        val audioFormat = MediaFormat.createAudioFormat(
                            MediaFormat.MIMETYPE_AUDIO_AAC,
                            AUDIO_SAMPLE_RATE,
                            AUDIO_CHANNEL_COUNT
                        ).apply {
                            setInteger(
                                MediaFormat.KEY_AAC_PROFILE,
                                MediaCodecInfo.CodecProfileLevel.AACObjectLC
                            )
                            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE_BPS)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, max(minBufSize * 2, 16384))
                        }

                        val aEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                            configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                            start()
                        }

                        val recorder = AudioRecord(
                            MediaRecorder.AudioSource.MIC,
                            AUDIO_SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            max(minBufSize * 4, 32768)
                        )
                        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                            recorder.release()
                            aEncoder.stop()
                            aEncoder.release()
                            Log.w(TAG, "AudioRecord не инициализирован — продолжаем без звука")
                            recordAudioEnabled = false
                        } else {
                            audioEncoder = aEncoder
                            audioRecord = recorder
                            recorder.startRecording()
                        }
                    } catch (audioError: Throwable) {
                        Log.w(TAG, "Не удалось запустить запись звука: ${audioError.message}")
                        recordAudioEnabled = false
                        safeReleaseAudio()
                    }
                }
            }

            // 3. Мультиплексор MP4
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            videoTrackIndex = -1
            audioTrackIndex = -1
            muxerStarted = false
            lastVideoPtsUs = 0L
            lastAudioPtsUs = 0L
            recordingStartMs = SystemClock.elapsedRealtime()
            isRecording.set(true)

            // 4. Фоновые потоки выгрузки видео и аудио буферов в MediaMuxer
            videoDrainThread = Thread({ drainVideoEncoder() }, "ProCam-VideoDrain").apply {
                start()
            }
            if (recordAudioEnabled && audioEncoder != null && audioRecord != null) {
                audioThread = Thread({ recordAndDrainAudio() }, "ProCam-AudioDrain").apply {
                    start()
                }
            }

            Result.success(surface)
        } catch (e: Throwable) {
            Log.e(TAG, "Ошибка запуска записи видео", e)
            cleanupAll()
            outputFile?.delete()
            outputFile = null
            Result.failure(e)
        }
    }

    /**
     * Создаёт и настраивает H.264-энкодер с приоритетом AVCProfileHigh и битрейтом 35 Мбит/с.
     * При отказе конкретного аппаратного кодека выполняет каскадный откат параметров.
     */
    private fun createAndConfigureVideoEncoder(
        width: Int,
        height: Int,
        fps: Int,
        bitrateBps: Int
    ): MediaCodec {
        val level = if (fps >= HIGH_VIDEO_FPS) {
            MediaCodecInfo.CodecProfileLevel.AVCLevel42
        } else {
            MediaCodecInfo.CodecProfileLevel.AVCLevel41
        }

        val configs = listOf(
            EncoderProfileConfig(
                bitrateBps = bitrateBps,
                profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                level = level,
                bitrateMode = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
                label = "AVCProfileHigh/Level${if (fps >= HIGH_VIDEO_FPS) "4.2" else "4.1"}/VBR/${bitrateBps / 1_000_000}Mbps"
            ),
            EncoderProfileConfig(
                bitrateBps = bitrateBps,
                profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                level = null,
                bitrateMode = null,
                label = "AVCProfileHigh/${bitrateBps / 1_000_000}Mbps"
            ),
            EncoderProfileConfig(
                bitrateBps = bitrateBps,
                profile = null,
                level = null,
                bitrateMode = null,
                label = "DefaultProfile/${bitrateBps / 1_000_000}Mbps"
            ),
            EncoderProfileConfig(
                bitrateBps = FALLBACK_VIDEO_BITRATE_BPS,
                profile = null,
                level = null,
                bitrateMode = null,
                label = "FallbackProfile/${FALLBACK_VIDEO_BITRATE_BPS / 1_000_000}Mbps"
            )
        )

        var lastError: Throwable? = null
        for (config in configs) {
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                val format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC,
                    width,
                    height
                ).apply {
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    )
                    setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateBps)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_SEC)
                    if (config.profile != null) {
                        setInteger(MediaFormat.KEY_PROFILE, config.profile)
                    }
                    if (config.level != null) {
                        setInteger(MediaFormat.KEY_LEVEL, config.level)
                    }
                    if (config.bitrateMode != null) {
                        setInteger(MediaFormat.KEY_BITRATE_MODE, config.bitrateMode)
                    }
                }
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                Log.i(TAG, "Видеоэнкодер настроен: ${width}x${height} @ ${fps}fps, ${config.label}")
                return encoder
            } catch (e: Throwable) {
                lastError = e
                Log.w(TAG, "Конфигурация энкодера ${config.label} отклонена: ${e.message}")
                try {
                    encoder.release()
                } catch (_: Throwable) {
                }
            }
        }

        throw IOException("Не удалось настроить H.264 видеоэнкодер", lastError)
    }

    /**
     * Корректно завершает запись MP4, дожидаясь EOS видео и аудио дорожек.
     * Перед вызовом обязательно остановите отправку кадров из CameraGLRenderer.
     */
    fun stopRecording(): Result<RecordedVideoFile> {
        if (!isRecording.compareAndSet(true, false)) {
            return Result.failure(IllegalStateException("Активная запись видео отсутствует"))
        }

        val durationMs = max(SystemClock.elapsedRealtime() - recordingStartMs, 0L)

        return try {
            try {
                videoEncoder?.signalEndOfInputStream()
            } catch (e: Throwable) {
                Log.w(TAG, "Не удалось отправить EOS видеоэнкодеру: ${e.message}")
            }

            audioThread?.join(THREAD_JOIN_TIMEOUT_MS)
            videoDrainThread?.join(THREAD_JOIN_TIMEOUT_MS)

            val file = outputFile
                ?: throw IOException("Файл видеозаписи потерян")

            val wasMuxerStarted = synchronized(muxerLock) { muxerStarted }
            cleanupAll()

            if (!wasMuxerStarted || !file.exists() || file.length() == 0L) {
                file.delete()
                throw IOException("Видеозапись слишком короткая или не содержит кадров")
            }

            Result.success(
                RecordedVideoFile(
                    file = file,
                    durationMs = durationMs,
                    width = videoWidth,
                    height = videoHeight
                )
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Ошибка остановки видеозаписи", e)
            val failedFile = outputFile
            cleanupAll()
            failedFile?.delete()
            outputFile = null
            Result.failure(e)
        } finally {
            videoDrainThread = null
            audioThread = null
        }
    }

    private fun drainVideoEncoder() {
        val encoder = videoEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopDeadlineNs = 0L

        while (true) {
            if (!isRecording.get() && stopDeadlineNs == 0L) {
                stopDeadlineNs = SystemClock.elapsedRealtimeNanos() + EOS_DRAIN_TIMEOUT_NS
            }

            val outputIndex = try {
                encoder.dequeueOutputBuffer(bufferInfo, DEQUEUE_TIMEOUT_US)
            } catch (e: Throwable) {
                Log.w(TAG, "Прерывание чтения видеоэнкодера: ${e.message}")
                break
            }

            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!isRecording.get() && SystemClock.elapsedRealtimeNanos() >= stopDeadlineNs) {
                        break
                    }
                }

                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }

                outputIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outputIndex)
                    if (encodedData != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                if (bufferInfo.presentationTimeUs < lastVideoPtsUs) {
                                    bufferInfo.presentationTimeUs = lastVideoPtsUs + 1L
                                }
                                lastVideoPtsUs = bufferInfo.presentationTimeUs
                                muxer?.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                            }
                        }
                    }

                    encoder.releaseOutputBuffer(outputIndex, false)

                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun recordAndDrainAudio() {
        val recorder = audioRecord ?: return
        val encoder = audioEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val pcmBuffer = ByteArray(PCM_CHUNK_BYTES)
        val audioStartNs = SystemClock.elapsedRealtimeNanos()

        while (isRecording.get()) {
            val bytesRead = try {
                recorder.read(pcmBuffer, 0, pcmBuffer.size)
            } catch (_: Throwable) {
                break
            }
            if (bytesRead > 0) {
                val inputIndex = encoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        inputBuffer.clear()
                        inputBuffer.put(pcmBuffer, 0, bytesRead)
                        val ptsUs = (SystemClock.elapsedRealtimeNanos() - audioStartNs) / 1000L
                        encoder.queueInputBuffer(inputIndex, 0, bytesRead, ptsUs, 0)
                    }
                }
            }
            drainAudioOutput(encoder, bufferInfo, waitForEos = false)
        }

        // Отправляем EOS в аудиоэнкодер
        try {
            val inputIndex = encoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (inputIndex >= 0) {
                val ptsUs = (SystemClock.elapsedRealtimeNanos() - audioStartNs) / 1000L
                encoder.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainAudioOutput(encoder, bufferInfo, waitForEos = true)
        } catch (e: Throwable) {
            Log.w(TAG, "Ошибка завершения аудиоэнкодера: ${e.message}")
        }
    }

    private fun drainAudioOutput(
        encoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        waitForEos: Boolean
    ) {
        while (true) {
            val outputIndex = encoder.dequeueOutputBuffer(bufferInfo, if (waitForEos) DEQUEUE_TIMEOUT_US else 0L)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }

                outputIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outputIndex)
                    if (encodedData != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                if (bufferInfo.presentationTimeUs < lastAudioPtsUs) {
                                    bufferInfo.presentationTimeUs = lastAudioPtsUs + 1L
                                }
                                lastAudioPtsUs = bufferInfo.presentationTimeUs
                                muxer?.writeSampleData(audioTrackIndex, encodedData, bufferInfo)
                            }
                        }
                    }
                    encoder.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        val m = muxer ?: return
        if (muxerStarted) return
        val hasVideo = videoTrackIndex >= 0
        val hasAudioOrDisabled = !recordAudioEnabled || audioTrackIndex >= 0
        if (hasVideo && hasAudioOrDisabled) {
            m.start()
            muxerStarted = true
        }
    }

    private fun cleanupAll() {
        safeReleaseAudio()

        try {
            inputSurface?.release()
        } catch (_: Throwable) {
        } finally {
            inputSurface = null
        }

        try {
            videoEncoder?.stop()
        } catch (_: Throwable) {
        }
        try {
            videoEncoder?.release()
        } catch (_: Throwable) {
        } finally {
            videoEncoder = null
        }

        synchronized(muxerLock) {
            try {
                if (muxerStarted) {
                    muxer?.stop()
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Ошибка остановки MediaMuxer: ${e.message}")
            }
            try {
                muxer?.release()
            } catch (_: Throwable) {
            } finally {
                muxer = null
                muxerStarted = false
                videoTrackIndex = -1
                audioTrackIndex = -1
            }
        }
    }

    private fun safeReleaseAudio() {
        try {
            audioRecord?.stop()
        } catch (_: Throwable) {
        }
        try {
            audioRecord?.release()
        } catch (_: Throwable) {
        } finally {
            audioRecord = null
        }

        try {
            audioEncoder?.stop()
        } catch (_: Throwable) {
        }
        try {
            audioEncoder?.release()
        } catch (_: Throwable) {
        } finally {
            audioEncoder = null
        }
    }

    fun release() {
        if (isRecording.get()) {
            stopRecording()
        } else {
            cleanupAll()
        }
    }

    private data class EncoderProfileConfig(
        val bitrateBps: Int,
        val profile: Int?,
        val level: Int?,
        val bitrateMode: Int?,
        val label: String
    )

    companion object {
        private const val TAG = "VideoRecorderManager"
        const val DEFAULT_VIDEO_WIDTH = 1080
        const val DEFAULT_VIDEO_HEIGHT = 1920
        const val DEFAULT_VIDEO_FPS = 30
        const val HIGH_VIDEO_FPS = 60
        const val DEFAULT_VIDEO_BITRATE_BPS = 35_000_000
        private const val FALLBACK_VIDEO_BITRATE_BPS = 20_000_000
        private const val MIN_SAFE_BITRATE_BPS = 2_000_000
        private const val I_FRAME_INTERVAL_SEC = 1
        private const val AUDIO_SAMPLE_RATE = 44100
        private const val AUDIO_CHANNEL_COUNT = 1
        private const val AUDIO_BITRATE_BPS = 128_000
        private const val PCM_CHUNK_BYTES = 4096
        private const val DEQUEUE_TIMEOUT_US = 10_000L
        private const val EOS_DRAIN_TIMEOUT_NS = 1_500_000_000L
        private const val THREAD_JOIN_TIMEOUT_MS = 2_500L

        private fun alignTo16(value: Int): Int = ((max(value, 16) + 15) / 16) * 16
    }
}
