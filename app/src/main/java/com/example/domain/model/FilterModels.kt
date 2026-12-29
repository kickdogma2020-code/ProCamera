package com.example.domain.model

/**
 * Категории профессиональной библиотеки фильтров.
 * Все отображаемые названия строго на русском языке.
 */
enum class FilterCategory(
    val id: String,
    val titleRu: String
) {
    PORTRAIT_RETOUCH(id = "portrait_retouch", titleRu = "Портрет и Ретушь"),
    CINEMA_FILM(id = "cinema_film", titleRu = "Кино и Плёнка"),
    BLACK_AND_WHITE(id = "black_and_white", titleRu = "Чёрно-белое"),
    COLOR_ATMOSPHERE(id = "color_atmosphere", titleRu = "Цвет и Атмосфера")
}

/**
 * Параметры портретной ретуши в реальном времени (нормализованный диапазон 0f..1f).
 */
data class RetouchParams(
    val skinSmoothing: Float = 0f,
    val eyeBrightening: Float = 0f,
    val skinToneWarmth: Float = 0f
) {
    val clamped: RetouchParams
        get() = copy(
            skinSmoothing = skinSmoothing.coerceIn(0f, 1f),
            eyeBrightening = eyeBrightening.coerceIn(0f, 1f),
            skinToneWarmth = skinToneWarmth.coerceIn(0f, 1f)
        )
}

/**
 * Нормализованные 2D/3D координаты маски лица, глаз, носа и улыбки [0..1]
 * от верхнего левого угла кадра. Заполняется трекером MediaPipe Face Landmarker.
 */
data class FaceRetouchMask(
    val isDetected: Boolean = false,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.45f,
    val radiusX: Float = 0.22f,
    val radiusY: Float = 0.30f,
    val rotationRadians: Float = 0f,
    val leftEyeX: Float = 0.42f,
    val leftEyeY: Float = 0.40f,
    val rightEyeX: Float = 0.58f,
    val rightEyeY: Float = 0.40f,
    val eyeRadius: Float = 0.045f,
    val noseX: Float = 0.50f,
    val noseY: Float = 0.49f,
    val noseZ: Float = -0.05f,
    val headYaw: Float = 0f,
    val headPitch: Float = 0f,
    val mouthCenterX: Float = 0.50f,
    val mouthCenterY: Float = 0.59f,
    val mouthRadiusX: Float = 0.085f,
    val mouthRadiusY: Float = 0.038f,
    val confidence: Float = 0f
) {
    companion object {
        val Empty = FaceRetouchMask(isDetected = false)
    }
}

/**
 * Полный набор параметров цветокоррекции и оптических эффектов для GLSL-шейдера OpenGL ES 3.0.
 *
 * @property colorMatrix Матрица 3x3 (9 элементов, порядок column-major для OpenGL glUniformMatrix3fv).
 * @property colorOffset Смещение RGB после применения матрицы (3 элемента).
 * @property shadowTint Оттенок теней для раздельного тонирования (split-toning), диапазон -0.25..+0.25.
 * @property highlightTint Оттенок светов для раздельного тонирования, диапазон -0.25..+0.25.
 * @property exposure Экспозиция в стопах (EV), нейтральное значение 0.0.
 * @property contrast Контраст вокруг средней точки, нейтральное значение 1.0.
 * @property saturation Насыщенность цвета, нейтральное значение 1.0 (0.0 — ч/б).
 * @property temperature Баланс температуры (-1.0 холоднее, +1.0 теплее).
 * @property tint Баланс оттенка (-1.0 зелёный, +1.0 пурпурный).
 * @property vignetteStrength Интенсивность виньетирования (0.0..1.0).
 * @property vignetteSoftness Мягкость градиента виньетки (0.2..0.9).
 * @property grainAmount Сила плёночного зерна (0.0..0.25).
 * @property blackLift Подъём точки чёрного для матового/киноэффекта (0.0..0.15).
 * @property clarity Локальный микроконтраст (-0.5..+0.5).
 * @property halationStrength Кино-ореол Kodak Vision3 (красно-оранжевое свечение вокруг ярких светов).
 * @property bloomStrength Рассеивающий оптический софт-фильтр Black Pro-Mist (мягкий bloom).
 * @property chromaticAberration Радиальная хроматическая аберрация (смещение R/B каналов к краям).
 * @property skinToneProtect Защита тёплых тонов кожи от сдвига в холодные/бирюзовые тени (Teal & Orange).
 * @property yellowSuppress Подавление жёлтого света уличных фонарей с переводом в сине-пурпурный неон.
 * @property studioLight3D Виртуальный 3D-софтбокс по координатам лица и скул из MediaPipe.
 * @property subsurfaceScattering Подповерхностное рассеивание (SSS) тёплого света в зоне кожи лица.
 * @property smileEnhance Локальный микроконтраст и мягкое осветление области глаз и улыбки.
 * @property defaultRetouch Базовая портретная ретушь, рекомендуемая для данного пресета.
 */
data class FilterParams(
    val colorMatrix: FloatArray = IDENTITY_MATRIX,
    val colorOffset: FloatArray = ZERO_VEC3,
    val shadowTint: FloatArray = ZERO_VEC3,
    val highlightTint: FloatArray = ZERO_VEC3,
    val exposure: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vignetteStrength: Float = 0f,
    val vignetteSoftness: Float = 0.55f,
    val grainAmount: Float = 0f,
    val blackLift: Float = 0f,
    val clarity: Float = 0f,
    val halationStrength: Float = 0f,
    val bloomStrength: Float = 0f,
    val chromaticAberration: Float = 0f,
    val skinToneProtect: Float = 0f,
    val yellowSuppress: Float = 0f,
    val studioLight3D: Float = 0f,
    val subsurfaceScattering: Float = 0f,
    val smileEnhance: Float = 0f,
    val defaultRetouch: RetouchParams = RetouchParams()
) {
    init {
        require(colorMatrix.size == 9) { "colorMatrix должна содержать ровно 9 элементов (3x3)" }
        require(colorOffset.size == 3) { "colorOffset должен содержать ровно 3 элемента (RGB)" }
        require(shadowTint.size == 3) { "shadowTint должен содержать ровно 3 элемента (RGB)" }
        require(highlightTint.size == 3) { "highlightTint должен содержать ровно 3 элемента (RGB)" }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FilterParams) return false
        return colorMatrix.contentEquals(other.colorMatrix) &&
            colorOffset.contentEquals(other.colorOffset) &&
            shadowTint.contentEquals(other.shadowTint) &&
            highlightTint.contentEquals(other.highlightTint) &&
            exposure == other.exposure &&
            contrast == other.contrast &&
            saturation == other.saturation &&
            temperature == other.temperature &&
            tint == other.tint &&
            vignetteStrength == other.vignetteStrength &&
            vignetteSoftness == other.vignetteSoftness &&
            grainAmount == other.grainAmount &&
            blackLift == other.blackLift &&
            clarity == other.clarity &&
            halationStrength == other.halationStrength &&
            bloomStrength == other.bloomStrength &&
            chromaticAberration == other.chromaticAberration &&
            skinToneProtect == other.skinToneProtect &&
            yellowSuppress == other.yellowSuppress &&
            studioLight3D == other.studioLight3D &&
            subsurfaceScattering == other.subsurfaceScattering &&
            smileEnhance == other.smileEnhance &&
            defaultRetouch == other.defaultRetouch
    }

    override fun hashCode(): Int {
        var result = colorMatrix.contentHashCode()
        result = 31 * result + colorOffset.contentHashCode()
        result = 31 * result + shadowTint.contentHashCode()
        result = 31 * result + highlightTint.contentHashCode()
        result = 31 * result + exposure.hashCode()
        result = 31 * result + contrast.hashCode()
        result = 31 * result + saturation.hashCode()
        result = 31 * result + temperature.hashCode()
        result = 31 * result + tint.hashCode()
        result = 31 * result + vignetteStrength.hashCode()
        result = 31 * result + vignetteSoftness.hashCode()
        result = 31 * result + grainAmount.hashCode()
        result = 31 * result + blackLift.hashCode()
        result = 31 * result + clarity.hashCode()
        result = 31 * result + halationStrength.hashCode()
        result = 31 * result + bloomStrength.hashCode()
        result = 31 * result + chromaticAberration.hashCode()
        result = 31 * result + skinToneProtect.hashCode()
        result = 31 * result + yellowSuppress.hashCode()
        result = 31 * result + studioLight3D.hashCode()
        result = 31 * result + subsurfaceScattering.hashCode()
        result = 31 * result + smileEnhance.hashCode()
        result = 31 * result + defaultRetouch.hashCode()
        return result
    }

    companion object {
        val IDENTITY_MATRIX: FloatArray = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f
        )

        val ZERO_VEC3: FloatArray = floatArrayOf(0f, 0f, 0f)

        /**
         * Преобразует построчную (row-major) матрицу 3x3 в формат column-major для OpenGL ES.
         */
        fun rowMajorMatrix3(
            r0c0: Float, r0c1: Float, r0c2: Float,
            r1c0: Float, r1c1: Float, r1c2: Float,
            r2c0: Float, r2c1: Float, r2c2: Float
        ): FloatArray = floatArrayOf(
            r0c0, r1c0, r2c0,
            r0c1, r1c1, r2c1,
            r0c2, r1c2, r2c2
        )
    }
}

/**
 * Описание одного фильтра из библиотеки пресетов.
 */
data class CameraFilter(
    val id: String,
    val nameRu: String,
    val shortDescriptionRu: String,
    val category: FilterCategory,
    val params: FilterParams
)
