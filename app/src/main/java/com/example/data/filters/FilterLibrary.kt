package com.example.data.filters

import com.example.domain.model.CameraFilter
import com.example.domain.model.FilterCategory
import com.example.domain.model.FilterParams
import com.example.domain.model.FilterParams.Companion.rowMajorMatrix3
import com.example.domain.model.RetouchParams

/**
 * Профессиональная библиотека из 28 калиброванных фильтров на русском языке
 * (18 базовых + 10 современных оптических, кинематографических и 3D-портретных пресетов):
 * - Портрет и Ретушь (8)
 * - Кино и Плёнка (7)
 * - Чёрно-белое (3)
 * - Цвет и Атмосфера (10)
 */
object FilterLibrary {

    val categoryOrder: List<FilterCategory> = listOf(
        FilterCategory.PORTRAIT_RETOUCH,
        FilterCategory.CINEMA_FILM,
        FilterCategory.BLACK_AND_WHITE,
        FilterCategory.COLOR_ATMOSPHERE
    )

    val allFilters: List<CameraFilter> = listOf(
        // =====================================================================
        // 1. ПОРТРЕТ И РЕТУШЬ (8 пресетов)
        // =====================================================================
        CameraFilter(
            id = "original",
            nameRu = "Оригинал",
            shortDescriptionRu = "Чистая передача цвета без обработки",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams()
        ),
        CameraFilter(
            id = "studio_light",
            nameRu = "Студийный свет",
            shortDescriptionRu = "Мягкий ключевой свет и чистые тона кожи",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.04f, 0.02f, -0.01f,
                    0.01f, 1.02f, 0.00f,
                    0.00f, 0.02f, 1.03f
                ),
                shadowTint = floatArrayOf(-0.01f, 0.00f, 0.02f),
                highlightTint = floatArrayOf(0.03f, 0.02f, 0.01f),
                exposure = 0.18f,
                contrast = 1.08f,
                saturation = 0.96f,
                temperature = 0.06f,
                tint = 0.03f,
                vignetteStrength = 0.18f,
                vignetteSoftness = 0.65f,
                clarity = 0.12f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.35f,
                    eyeBrightening = 0.35f,
                    skinToneWarmth = 0.18f
                )
            )
        ),
        CameraFilter(
            id = "natural_retouch",
            nameRu = "Натуральная ретушь",
            shortDescriptionRu = "Деликатное выравнивание кожи с сохранением фактуры",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.03f, 0.02f, 0.00f,
                    0.01f, 1.01f, 0.01f,
                    0.00f, 0.01f, 0.98f
                ),
                shadowTint = floatArrayOf(0.01f, 0.00f, 0.00f),
                highlightTint = floatArrayOf(0.02f, 0.01f, 0.00f),
                exposure = 0.10f,
                contrast = 1.03f,
                saturation = 1.02f,
                temperature = 0.09f,
                tint = 0.04f,
                vignetteStrength = 0.12f,
                vignetteSoftness = 0.70f,
                clarity = -0.05f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.55f,
                    eyeBrightening = 0.28f,
                    skinToneWarmth = 0.24f
                )
            )
        ),
        CameraFilter(
            id = "gloss",
            nameRu = "Глянец",
            shortDescriptionRu = "Журнальный контраст, сияющие глаза и ровный тон",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.08f, 0.03f, -0.02f,
                    0.00f, 1.04f, 0.00f,
                    -0.01f, 0.02f, 1.06f
                ),
                shadowTint = floatArrayOf(-0.02f, -0.01f, 0.03f),
                highlightTint = floatArrayOf(0.05f, 0.03f, 0.02f),
                exposure = 0.14f,
                contrast = 1.18f,
                saturation = 1.08f,
                temperature = 0.04f,
                tint = 0.06f,
                vignetteStrength = 0.24f,
                vignetteSoftness = 0.58f,
                clarity = 0.18f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.65f,
                    eyeBrightening = 0.55f,
                    skinToneWarmth = 0.20f
                )
            )
        ),
        CameraFilter(
            id = "fashion_matte",
            nameRu = "Фэшн-матовый",
            shortDescriptionRu = "Приподнятые тени и бархатистая журнальная пластика",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.01f, 0.04f, 0.01f,
                    0.02f, 0.99f, 0.02f,
                    0.02f, 0.02f, 0.95f
                ),
                colorOffset = floatArrayOf(0.02f, 0.015f, 0.015f),
                shadowTint = floatArrayOf(0.03f, 0.01f, 0.03f),
                highlightTint = floatArrayOf(0.04f, 0.03f, 0.00f),
                exposure = 0.06f,
                contrast = 0.94f,
                saturation = 0.84f,
                temperature = 0.07f,
                tint = 0.05f,
                vignetteStrength = 0.22f,
                vignetteSoftness = 0.62f,
                grainAmount = 0.03f,
                blackLift = 0.075f,
                clarity = -0.06f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.45f,
                    eyeBrightening = 0.30f,
                    skinToneWarmth = 0.15f
                )
            )
        ),
        CameraFilter(
            id = "studio_3d_light",
            nameRu = "Студийный блик (3D Свет)",
            shortDescriptionRu = "Виртуальный софтбокс по 3D-точкам лица и объём скул",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.03f, 0.02f, 0.00f,
                    0.01f, 1.02f, 0.00f,
                    0.00f, 0.01f, 1.01f
                ),
                shadowTint = floatArrayOf(-0.02f, -0.01f, 0.02f),
                highlightTint = floatArrayOf(0.04f, 0.03f, 0.01f),
                exposure = 0.04f,
                contrast = 1.12f,
                saturation = 0.98f,
                temperature = 0.05f,
                vignetteStrength = 0.26f,
                vignetteSoftness = 0.56f,
                clarity = 0.10f,
                studioLight3D = 0.88f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.32f,
                    eyeBrightening = 0.42f,
                    skinToneWarmth = 0.16f
                )
            )
        ),
        CameraFilter(
            id = "porcelain_sss",
            nameRu = "Фарфоровая кожа (SSS)",
            shortDescriptionRu = "Мягкое тёплое подповерхностное свечение без мыла",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.04f, 0.02f, 0.01f,
                    0.01f, 1.02f, 0.01f,
                    0.01f, 0.01f, 1.02f
                ),
                highlightTint = floatArrayOf(0.04f, 0.02f, 0.02f),
                exposure = 0.10f,
                contrast = 1.02f,
                saturation = 0.95f,
                temperature = 0.06f,
                tint = 0.05f,
                vignetteStrength = 0.14f,
                vignetteSoftness = 0.68f,
                bloomStrength = 0.22f,
                subsurfaceScattering = 0.85f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.28f,
                    eyeBrightening = 0.30f,
                    skinToneWarmth = 0.22f
                )
            )
        ),
        CameraFilter(
            id = "expressive_gaze",
            nameRu = "Выразительный взгляд",
            shortDescriptionRu = "Локальный микроконтраст и мягкая подсветка глаз и улыбки",
            category = FilterCategory.PORTRAIT_RETOUCH,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.04f, 0.01f, 0.00f,
                    0.00f, 1.03f, 0.00f,
                    0.00f, 0.01f, 1.04f
                ),
                exposure = 0.08f,
                contrast = 1.10f,
                saturation = 1.04f,
                temperature = 0.03f,
                tint = 0.02f,
                vignetteStrength = 0.16f,
                vignetteSoftness = 0.64f,
                clarity = 0.14f,
                smileEnhance = 0.90f,
                defaultRetouch = RetouchParams(
                    skinSmoothing = 0.24f,
                    eyeBrightening = 0.68f,
                    skinToneWarmth = 0.14f
                )
            )
        ),

        // =====================================================================
        // 2. КИНО И ПЛЁНКА (7 пресетов)
        // =====================================================================
        CameraFilter(
            id = "kodak_gold_200",
            nameRu = "Kodak Gold 200",
            shortDescriptionRu = "Тёплая солнечная эмульсия с золотыми светами",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.12f, 0.06f, -0.04f,
                    0.03f, 1.03f, -0.02f,
                    -0.06f, 0.03f, 0.89f
                ),
                shadowTint = floatArrayOf(0.04f, 0.02f, -0.03f),
                highlightTint = floatArrayOf(0.08f, 0.05f, -0.04f),
                exposure = 0.08f,
                contrast = 1.12f,
                saturation = 1.14f,
                temperature = 0.26f,
                tint = 0.02f,
                vignetteStrength = 0.25f,
                vignetteSoftness = 0.60f,
                grainAmount = 0.065f,
                blackLift = 0.03f,
                clarity = 0.06f
            )
        ),
        CameraFilter(
            id = "fujifilm_velvia",
            nameRu = "Fujifilm Velvia",
            shortDescriptionRu = "Насыщенный слайд с глубокими зелёными и синими",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.08f, -0.03f, -0.02f,
                    -0.02f, 1.11f, -0.01f,
                    -0.02f, 0.04f, 1.10f
                ),
                shadowTint = floatArrayOf(-0.02f, 0.02f, 0.04f),
                highlightTint = floatArrayOf(0.03f, 0.02f, 0.04f),
                exposure = -0.04f,
                contrast = 1.24f,
                saturation = 1.28f,
                temperature = -0.04f,
                tint = 0.08f,
                vignetteStrength = 0.30f,
                vignetteSoftness = 0.55f,
                grainAmount = 0.035f,
                blackLift = 0.01f,
                clarity = 0.16f
            )
        ),
        CameraFilter(
            id = "cinema_35mm",
            nameRu = "Кинолента 35мм",
            shortDescriptionRu = "Классический teal & orange кинотеатральный грейдинг",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.10f, 0.02f, -0.08f,
                    -0.02f, 1.01f, 0.02f,
                    -0.05f, 0.06f, 1.07f
                ),
                shadowTint = floatArrayOf(-0.06f, 0.03f, 0.07f),
                highlightTint = floatArrayOf(0.09f, 0.04f, -0.03f),
                exposure = -0.02f,
                contrast = 1.18f,
                saturation = 0.94f,
                temperature = 0.08f,
                tint = -0.04f,
                vignetteStrength = 0.40f,
                vignetteSoftness = 0.52f,
                grainAmount = 0.075f,
                blackLift = 0.045f,
                clarity = 0.10f
            )
        ),
        CameraFilter(
            id = "archive_grain",
            nameRu = "Архивное зерно",
            shortDescriptionRu = "Выцветшие воспоминания и выраженная текстура плёнки",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.98f, 0.14f, 0.06f,
                    0.06f, 0.92f, 0.05f,
                    0.02f, 0.08f, 0.78f
                ),
                colorOffset = floatArrayOf(0.03f, 0.02f, 0.00f),
                shadowTint = floatArrayOf(0.05f, 0.03f, -0.01f),
                highlightTint = floatArrayOf(0.07f, 0.04f, -0.04f),
                exposure = 0.02f,
                contrast = 0.96f,
                saturation = 0.68f,
                temperature = 0.22f,
                tint = -0.02f,
                vignetteStrength = 0.48f,
                vignetteSoftness = 0.48f,
                grainAmount = 0.145f,
                blackLift = 0.085f,
                clarity = -0.08f
            )
        ),
        CameraFilter(
            id = "halation_vision3",
            nameRu = "Кино-ореол (Halation)",
            shortDescriptionRu = "Kodak Vision3 с красно-оранжевым ореолом вокруг бликов",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.09f, 0.03f, -0.05f,
                    -0.01f, 1.01f, 0.01f,
                    -0.04f, 0.04f, 1.02f
                ),
                shadowTint = floatArrayOf(-0.03f, 0.01f, 0.04f),
                highlightTint = floatArrayOf(0.07f, 0.02f, -0.03f),
                exposure = 0.02f,
                contrast = 1.16f,
                saturation = 1.04f,
                temperature = 0.10f,
                tint = 0.02f,
                vignetteStrength = 0.34f,
                vignetteSoftness = 0.56f,
                grainAmount = 0.075f,
                blackLift = 0.032f,
                clarity = 0.06f,
                halationStrength = 0.92f
            )
        ),
        CameraFilter(
            id = "pro_mist",
            nameRu = "Софт-фильтр (Pro-Mist)",
            shortDescriptionRu = "Рассеивающее свечение светов с глубокими тенями",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.03f, 0.02f, 0.00f,
                    0.01f, 1.01f, 0.01f,
                    0.00f, 0.02f, 1.00f
                ),
                shadowTint = floatArrayOf(-0.01f, 0.00f, 0.02f),
                highlightTint = floatArrayOf(0.04f, 0.03f, 0.01f),
                exposure = 0.06f,
                contrast = 1.06f,
                saturation = 0.96f,
                temperature = 0.06f,
                vignetteStrength = 0.24f,
                vignetteSoftness = 0.62f,
                grainAmount = 0.045f,
                blackLift = 0.018f,
                clarity = -0.22f,
                bloomStrength = 0.85f
            )
        ),
        CameraFilter(
            id = "classic_chrome",
            nameRu = "Классик Хром (Classic Chrome)",
            shortDescriptionRu = "Уличный профиль Fujifilm с глубокими холодными тенями",
            category = FilterCategory.CINEMA_FILM,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.00f, 0.03f, 0.01f,
                    0.02f, 0.99f, 0.02f,
                    -0.01f, 0.05f, 1.06f
                ),
                shadowTint = floatArrayOf(-0.04f, 0.00f, 0.04f),
                highlightTint = floatArrayOf(0.01f, 0.02f, 0.02f),
                exposure = -0.02f,
                contrast = 1.24f,
                saturation = 0.66f,
                temperature = -0.08f,
                tint = -0.02f,
                vignetteStrength = 0.28f,
                vignetteSoftness = 0.54f,
                grainAmount = 0.055f,
                blackLift = 0.012f,
                clarity = 0.20f
            )
        ),

        // =====================================================================
        // 3. ЧЁРНО-БЕЛОЕ (3 пресета)
        // =====================================================================
        CameraFilter(
            id = "leica_monochrome",
            nameRu = "Лейка Монохром",
            shortDescriptionRu = "Богатые полутона и хрустящая микрорезкость",
            category = FilterCategory.BLACK_AND_WHITE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.34f, 0.56f, 0.10f,
                    0.34f, 0.56f, 0.10f,
                    0.34f, 0.56f, 0.10f
                ),
                shadowTint = floatArrayOf(0.00f, 0.00f, 0.01f),
                highlightTint = floatArrayOf(0.02f, 0.02f, 0.02f),
                exposure = 0.05f,
                contrast = 1.28f,
                saturation = 0.0f,
                vignetteStrength = 0.28f,
                vignetteSoftness = 0.58f,
                grainAmount = 0.04f,
                blackLift = 0.01f,
                clarity = 0.28f
            )
        ),
        CameraFilter(
            id = "noir",
            nameRu = "Нуар",
            shortDescriptionRu = "Драматичные глубокие тени и кинематографичный контраст",
            category = FilterCategory.BLACK_AND_WHITE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.42f, 0.48f, 0.10f,
                    0.42f, 0.48f, 0.10f,
                    0.42f, 0.48f, 0.10f
                ),
                shadowTint = floatArrayOf(-0.02f, -0.01f, 0.02f),
                highlightTint = floatArrayOf(0.04f, 0.04f, 0.03f),
                exposure = -0.14f,
                contrast = 1.48f,
                saturation = 0.0f,
                vignetteStrength = 0.58f,
                vignetteSoftness = 0.42f,
                grainAmount = 0.095f,
                blackLift = 0.0f,
                clarity = 0.22f
            )
        ),
        CameraFilter(
            id = "silver_age",
            nameRu = "Серебряный век",
            shortDescriptionRu = "Мягкое серебристо-тёплое тонирование ретро-отпечатка",
            category = FilterCategory.BLACK_AND_WHITE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.30f, 0.58f, 0.12f,
                    0.30f, 0.58f, 0.12f,
                    0.30f, 0.58f, 0.12f
                ),
                shadowTint = floatArrayOf(0.03f, 0.02f, 0.01f),
                highlightTint = floatArrayOf(0.06f, 0.04f, 0.00f),
                exposure = 0.08f,
                contrast = 1.06f,
                saturation = 0.0f,
                vignetteStrength = 0.36f,
                vignetteSoftness = 0.56f,
                grainAmount = 0.08f,
                blackLift = 0.065f,
                clarity = 0.08f
            )
        ),

        // =====================================================================
        // 4. ЦВЕТ И АТМОСФЕРА (10 пресетов)
        // =====================================================================
        CameraFilter(
            id = "golden_hour",
            nameRu = "Золотой час",
            shortDescriptionRu = "Закатное янтарное свечение и мягкий контраст",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.14f, 0.07f, -0.05f,
                    0.02f, 1.02f, -0.03f,
                    -0.07f, 0.02f, 0.85f
                ),
                shadowTint = floatArrayOf(0.06f, 0.01f, -0.03f),
                highlightTint = floatArrayOf(0.12f, 0.06f, -0.05f),
                exposure = 0.10f,
                contrast = 1.08f,
                saturation = 1.18f,
                temperature = 0.36f,
                tint = 0.06f,
                vignetteStrength = 0.24f,
                vignetteSoftness = 0.64f,
                blackLift = 0.025f,
                clarity = 0.04f
            )
        ),
        CameraFilter(
            id = "scandinavia",
            nameRu = "Скандинавия",
            shortDescriptionRu = "Воздушные прохладные светлые тона и чистый минимализм",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.95f, 0.02f, 0.03f,
                    0.01f, 1.01f, 0.02f,
                    0.02f, 0.04f, 1.09f
                ),
                shadowTint = floatArrayOf(-0.02f, 0.01f, 0.05f),
                highlightTint = floatArrayOf(0.01f, 0.02f, 0.05f),
                exposure = 0.18f,
                contrast = 0.96f,
                saturation = 0.78f,
                temperature = -0.22f,
                tint = -0.03f,
                vignetteStrength = 0.10f,
                vignetteSoftness = 0.72f,
                blackLift = 0.045f,
                clarity = 0.06f
            )
        ),
        CameraFilter(
            id = "tokyo_neon",
            nameRu = "Токио Неон",
            shortDescriptionRu = "Ночной киберпанк с маджентой и неоновым цианом",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.12f, -0.06f, 0.08f,
                    -0.06f, 0.98f, 0.06f,
                    0.04f, 0.08f, 1.18f
                ),
                shadowTint = floatArrayOf(-0.04f, 0.04f, 0.11f),
                highlightTint = floatArrayOf(0.11f, -0.03f, 0.09f),
                exposure = -0.02f,
                contrast = 1.24f,
                saturation = 1.30f,
                temperature = -0.18f,
                tint = 0.24f,
                vignetteStrength = 0.42f,
                vignetteSoftness = 0.46f,
                grainAmount = 0.055f,
                blackLift = 0.015f,
                clarity = 0.18f
            )
        ),
        CameraFilter(
            id = "warm_sand",
            nameRu = "Тёплый песок",
            shortDescriptionRu = "Благородная бежево-терракотовая эстетика пустыни",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.08f, 0.08f, -0.02f,
                    0.03f, 1.00f, 0.01f,
                    -0.04f, 0.06f, 0.86f
                ),
                colorOffset = floatArrayOf(0.02f, 0.01f, -0.01f),
                shadowTint = floatArrayOf(0.05f, 0.02f, -0.02f),
                highlightTint = floatArrayOf(0.08f, 0.05f, -0.02f),
                exposure = 0.08f,
                contrast = 1.02f,
                saturation = 0.86f,
                temperature = 0.28f,
                tint = 0.05f,
                vignetteStrength = 0.20f,
                vignetteSoftness = 0.65f,
                grainAmount = 0.04f,
                blackLift = 0.055f,
                clarity = 0.05f
            )
        ),
        CameraFilter(
            id = "cold_chrome",
            nameRu = "Холодный хром",
            shortDescriptionRu = "Стальной металлический блеск и чёткие контуры",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    0.96f, 0.00f, 0.06f,
                    0.00f, 1.02f, 0.03f,
                    0.03f, 0.05f, 1.12f
                ),
                shadowTint = floatArrayOf(-0.04f, 0.01f, 0.06f),
                highlightTint = floatArrayOf(0.00f, 0.04f, 0.07f),
                exposure = 0.02f,
                contrast = 1.22f,
                saturation = 0.72f,
                temperature = -0.26f,
                tint = -0.06f,
                vignetteStrength = 0.30f,
                vignetteSoftness = 0.54f,
                grainAmount = 0.025f,
                blackLift = 0.01f,
                clarity = 0.26f
            )
        ),
        CameraFilter(
            id = "cross_process",
            nameRu = "Кросс-процесс",
            shortDescriptionRu = "Экспериментальная проявка с изумрудом и лимоном",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.15f, -0.05f, -0.06f,
                    -0.05f, 1.08f, 0.05f,
                    0.08f, -0.06f, 1.04f
                ),
                shadowTint = floatArrayOf(-0.05f, 0.06f, 0.06f),
                highlightTint = floatArrayOf(0.10f, 0.08f, -0.08f),
                exposure = 0.04f,
                contrast = 1.20f,
                saturation = 1.16f,
                temperature = 0.05f,
                tint = -0.14f,
                vignetteStrength = 0.32f,
                vignetteSoftness = 0.50f,
                grainAmount = 0.07f,
                blackLift = 0.035f,
                clarity = 0.12f
            )
        ),
        CameraFilter(
            id = "blockbuster_teal_orange",
            nameRu = "Блокбастер (Teal & Orange)",
            shortDescriptionRu = "Бирюзовые тени с защитой естественного тёплого тона кожи",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.10f, 0.01f, -0.08f,
                    -0.03f, 1.02f, 0.04f,
                    -0.08f, 0.07f, 1.10f
                ),
                shadowTint = floatArrayOf(-0.12f, 0.04f, 0.11f),
                highlightTint = floatArrayOf(0.11f, 0.05f, -0.06f),
                exposure = 0.0f,
                contrast = 1.22f,
                saturation = 1.12f,
                temperature = 0.08f,
                tint = -0.04f,
                vignetteStrength = 0.34f,
                vignetteSoftness = 0.52f,
                grainAmount = 0.04f,
                blackLift = 0.018f,
                clarity = 0.14f,
                skinToneProtect = 0.92f
            )
        ),
        CameraFilter(
            id = "old_money",
            nameRu = "Тихая роскошь (Old Money)",
            shortDescriptionRu = "Благородные сливочно-бежевые тона и мягкие чёрные тени",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.04f, 0.05f, 0.00f,
                    0.02f, 1.01f, 0.02f,
                    -0.02f, 0.05f, 0.90f
                ),
                colorOffset = floatArrayOf(0.018f, 0.014f, 0.008f),
                shadowTint = floatArrayOf(0.03f, 0.02f, 0.00f),
                highlightTint = floatArrayOf(0.06f, 0.05f, 0.01f),
                exposure = 0.06f,
                contrast = 0.96f,
                saturation = 0.72f,
                temperature = 0.14f,
                tint = 0.02f,
                vignetteStrength = 0.18f,
                vignetteSoftness = 0.68f,
                grainAmount = 0.032f,
                blackLift = 0.058f,
                clarity = -0.04f
            )
        ),
        CameraFilter(
            id = "cyber_noir",
            nameRu = "Ночной неон (Cyber-Noir)",
            shortDescriptionRu = "Подавление жёлтых фонарей и холодный сине-пурпурный неон",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.05f, -0.06f, 0.09f,
                    -0.05f, 0.96f, 0.08f,
                    0.06f, 0.09f, 1.22f
                ),
                shadowTint = floatArrayOf(-0.06f, 0.01f, 0.12f),
                highlightTint = floatArrayOf(0.10f, -0.04f, 0.14f),
                exposure = -0.06f,
                contrast = 1.28f,
                saturation = 1.22f,
                temperature = -0.24f,
                tint = 0.22f,
                vignetteStrength = 0.44f,
                vignetteSoftness = 0.46f,
                grainAmount = 0.055f,
                blackLift = 0.01f,
                clarity = 0.22f,
                bloomStrength = 0.35f,
                yellowSuppress = 0.92f
            )
        ),
        CameraFilter(
            id = "vintage_aberration",
            nameRu = "Винтажная оптика (Аберрация)",
            shortDescriptionRu = "Хроматическая аберрация R/B каналов к краям кадра",
            category = FilterCategory.COLOR_ATMOSPHERE,
            params = FilterParams(
                colorMatrix = rowMajorMatrix3(
                    1.06f, 0.04f, -0.02f,
                    0.02f, 1.01f, 0.01f,
                    -0.03f, 0.04f, 0.95f
                ),
                shadowTint = floatArrayOf(0.03f, 0.02f, 0.00f),
                highlightTint = floatArrayOf(0.05f, 0.03f, -0.01f),
                exposure = 0.02f,
                contrast = 1.06f,
                saturation = 0.92f,
                temperature = 0.14f,
                tint = 0.02f,
                vignetteStrength = 0.42f,
                vignetteSoftness = 0.50f,
                grainAmount = 0.075f,
                blackLift = 0.04f,
                clarity = -0.08f,
                chromaticAberration = 0.85f
            )
        )
    )

    val defaultFilter: CameraFilter
        get() = allFilters.first()

    fun byCategory(category: FilterCategory): List<CameraFilter> =
        allFilters.filter { it.category == category }

    fun findById(id: String): CameraFilter =
        allFilters.firstOrNull { it.id == id } ?: defaultFilter
}
