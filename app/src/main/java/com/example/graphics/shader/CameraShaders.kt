package com.example.graphics.shader

/**
 * Вершинный и фрагментный шейдеры GLSL ES 3.0 для живых фильтров и портретной ретуши.
 *
 * Возможности фрагментного шейдера:
 * - Плавная регулировка интенсивности фильтра (uFilterIntensity: 0.0..1.0)
 * - Мгновенный режим «До / После» (uShowOriginal: 0 / 1)
 * - Двустороннее сглаживание кожи с разделением частот (Bilateral + Frequency Separation)
 * - Коррекция тона кожи по вероятности скинтона и эллиптической маске лица
 * - Осветление белков и усиление выразительности глаз по координатам MediaPipe
 * - Цветовая матрица 3x3, смещение, экспозиция, температура/оттенок, контраст, насыщенность
 * - Раздельное тонирование теней и светов (Split Toning), матовый подъём чёрного (Fade)
 * - Локальный микроконтраст (Clarity), виньетирование и динамическое плёночное зерно
 */
object CameraShaders {

    val VERTEX_SHADER: String = """
        #version 300 es
        precision highp float;

        layout(location = 0) in vec4 aPosition;
        layout(location = 1) in vec2 aTexCoord;

        uniform mat4 uMvpMatrix;
        uniform mat4 uTexMatrix;

        out vec2 vTexCoord;
        out vec2 vScreenUv;
        out vec2 vDisplayUv;

        void main() {
            gl_Position = uMvpMatrix * aPosition;
            vec4 transformedCoord = uTexMatrix * vec4(aTexCoord, 0.0, 1.0);
            vTexCoord = transformedCoord.xy;
            vScreenUv = aTexCoord;
            // Координаты от верхнего левого угла экрана для точного совпадения с маской MediaPipe
            vDisplayUv = vec2(aTexCoord.x, 1.0 - aTexCoord.y);
        }
    """.trimIndent()

    val FRAGMENT_SHADER: String = """
        #version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision highp float;

        in vec2 vTexCoord;
        in vec2 vScreenUv;
        in vec2 vDisplayUv;

        uniform samplerExternalOES uCameraTexture;
        uniform vec2 uTexelSize;

        // Режим «До / После» и общая интенсивность фильтра
        uniform int uShowOriginal;
        uniform float uFilterIntensity;
        uniform float uTime;

        // Параметры цветокоррекции пресета
        uniform mat3 uColorMatrix;
        uniform vec3 uColorOffset;
        uniform vec3 uShadowTint;
        uniform vec3 uHighlightTint;
        uniform float uExposure;
        uniform float uContrast;
        uniform float uSaturation;
        uniform float uTemperature;
        uniform float uTint;
        uniform float uVignetteStrength;
        uniform float uVignetteSoftness;
        uniform float uGrainAmount;
        uniform float uBlackLift;
        uniform float uClarity;

        // Параметры портретной ретуши по маске лица
        uniform int uFaceDetected;
        uniform vec2 uFaceCenter;
        uniform vec2 uFaceRadii;
        uniform float uFaceRotation;
        uniform vec2 uLeftEye;
        uniform vec2 uRightEye;
        uniform float uEyeRadius;
        uniform float uSkinSmoothing;
        uniform float uEyeBrightening;
        uniform float uSkinToneWarmth;

        out vec4 fragColor;

        const vec3 LUMA_WEIGHTS = vec3(0.2126, 0.7152, 0.0722);

        float luminance(vec3 c) {
            return dot(c, LUMA_WEIGHTS);
        }

        // Быстрый детерминированный генератор псевдослучайного шума для плёночного зерна
        float filmHash(vec2 p, float t) {
            vec3 p3 = fract(vec3(p.xyx) * 0.1031 + t * 0.037);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        // Вероятность того, что пиксель относится к тону кожи (в цветовом пространстве YCbCr)
        float skinLikelihood(vec3 rgb) {
            float y = 0.299 * rgb.r + 0.587 * rgb.g + 0.114 * rgb.b;
            float cb = -0.168736 * rgb.r - 0.331264 * rgb.g + 0.5 * rgb.b + 0.5;
            float cr = 0.5 * rgb.r - 0.418688 * rgb.g - 0.081312 * rgb.b + 0.5;

            float cbMask = smoothstep(0.27, 0.33, cb) * (1.0 - smoothstep(0.49, 0.55, cb));
            float crMask = smoothstep(0.49, 0.54, cr) * (1.0 - smoothstep(0.69, 0.76, cr));
            float lumaMask = smoothstep(0.08, 0.20, y) * (1.0 - smoothstep(0.92, 0.99, y));
            return cbMask * crMask * lumaMask;
        }

        // Повёрнутая эллиптическая маска лица в экранных координатах [0..1]
        float computeFaceMask(vec2 uv) {
            if (uFaceDetected == 0) {
                return 0.0;
            }
            vec2 delta = uv - uFaceCenter;
            float c = cos(-uFaceRotation);
            float s = sin(-uFaceRotation);
            vec2 rotated = vec2(delta.x * c - delta.y * s, delta.x * s + delta.y * c);
            vec2 safeRadii = max(uFaceRadii, vec2(0.04));
            float ellipseDist = length(rotated / safeRadii);
            return 1.0 - smoothstep(0.55, 1.15, ellipseDist);
        }

        // Мягкая маска области глаз (исключает чрезмерное размытие ресниц/радужки и подсвечивает взгляд)
        float computeEyeMask(vec2 uv) {
            if (uFaceDetected == 0) {
                return 0.0;
            }
            float r = max(uEyeRadius, 0.015);
            float dLeft = length((uv - uLeftEye) / vec2(r * 1.35, r * 0.85));
            float dRight = length((uv - uRightEye) / vec2(r * 1.35, r * 0.85));
            float leftMask = 1.0 - smoothstep(0.35, 1.05, dLeft);
            float rightMask = 1.0 - smoothstep(0.35, 1.05, dRight);
            return clamp(max(leftMask, rightMask), 0.0, 1.0);
        }

        // Двусторонний фильтр (Bilateral) с сохранением микрофактуры кожи (Frequency Separation)
        vec3 applyBilateralSkinRetouch(vec2 uv, vec3 baseColor, float maskStrength) {
            float strength = clamp(uSkinSmoothing * maskStrength, 0.0, 1.0);
            if (strength < 0.01) {
                return baseColor;
            }

            float baseLuma = luminance(baseColor);
            vec2 stepSize = uTexelSize * (2.6 + strength * 2.2);

            // Компактное 12-точечное кольцо для плавного двустороннего сглаживания в 60 FPS
            vec2 offsets[12];
            offsets[0]  = vec2( 1.0,  0.0);
            offsets[1]  = vec2(-1.0,  0.0);
            offsets[2]  = vec2( 0.0,  1.0);
            offsets[3]  = vec2( 0.0, -1.0);
            offsets[4]  = vec2( 0.707,  0.707);
            offsets[5]  = vec2(-0.707,  0.707);
            offsets[6]  = vec2( 0.707, -0.707);
            offsets[7]  = vec2(-0.707, -0.707);
            offsets[8]  = vec2( 1.85,  0.0);
            offsets[9]  = vec2(-1.85,  0.0);
            offsets[10] = vec2( 0.0,  1.85);
            offsets[11] = vec2( 0.0, -1.85);

            float spatialWeights[12];
            spatialWeights[0]  = 0.92;
            spatialWeights[1]  = 0.92;
            spatialWeights[2]  = 0.92;
            spatialWeights[3]  = 0.92;
            spatialWeights[4]  = 0.82;
            spatialWeights[5]  = 0.82;
            spatialWeights[6]  = 0.82;
            spatialWeights[7]  = 0.82;
            spatialWeights[8]  = 0.56;
            spatialWeights[9]  = 0.56;
            spatialWeights[10] = 0.56;
            spatialWeights[11] = 0.56;

            float sigmaColor = 0.065 + strength * 0.085;
            float invTwoSigmaSq = 1.0 / (2.0 * sigmaColor * sigmaColor);

            vec3 sumColor = baseColor * 1.25;
            float sumWeight = 1.25;

            for (int i = 0; i < 12; i++) {
                vec2 sampleUv = clamp(uv + offsets[i] * stepSize, vec2(0.001), vec2(0.999));
                vec3 sampleColor = texture(uCameraTexture, sampleUv).rgb;
                float colorDiff = length(sampleColor - baseColor);
                float lumaDiff = abs(luminance(sampleColor) - baseLuma);
                float rangeDist = colorDiff * 0.65 + lumaDiff * 0.35;
                float rangeWeight = exp(-(rangeDist * rangeDist) * invTwoSigmaSq);
                float w = spatialWeights[i] * rangeWeight;
                sumColor += sampleColor * w;
                sumWeight += w;
            }

            vec3 lowFreq = sumColor / max(sumWeight, 0.0001);
            // Frequency Separation: сохраняем часть естественной текстуры пор (high-frequency layer)
            vec3 highFreq = baseColor - lowFreq;
            float detailRetention = mix(0.45, 0.22, strength);
            vec3 reconstructed = lowFreq + highFreq * detailRetention;

            // Лёгкое выравнивание микро-красноты и деликатное сияние кожи
            reconstructed = mix(reconstructed, reconstructed * 1.035 + vec3(0.008, 0.005, 0.002), strength * 0.45);
            return mix(baseColor, clamp(reconstructed, 0.0, 1.0), strength);
        }

        // Коррекция тона кожи внутри маски (теплее / здоровее / ровнее)
        vec3 applySkinToneCorrection(vec3 color, float skinMask) {
            float amount = clamp(uSkinToneWarmth * skinMask, 0.0, 1.0);
            if (amount < 0.01) {
                return color;
            }
            vec3 target = vec3(
                color.r * (1.0 + 0.08 * amount) + 0.015 * amount,
                color.g * (1.0 + 0.03 * amount) + 0.006 * amount,
                color.b * (1.0 - 0.05 * amount)
            );
            // Мягкая компенсация чрезмерной яркости бликов на лбу/носу
            float luma = luminance(target);
            target = mix(target, target * 0.96, smoothstep(0.78, 0.96, luma) * amount * 0.35);
            return clamp(target, 0.0, 1.0);
        }

        // Осветление глаз и лёгкое повышение чёткости взгляда
        vec3 applyEyeBrightening(vec2 uv, vec3 color, float eyeMask) {
            float amount = clamp(uEyeBrightening * eyeMask, 0.0, 1.0);
            if (amount < 0.01) {
                return color;
            }
            vec2 px = uTexelSize * 1.4;
            vec3 blur = (
                texture(uCameraTexture, clamp(uv + vec2( px.x, 0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-px.x, 0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(0.0,  px.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(0.0, -px.y), 0.001, 0.999)).rgb
            ) * 0.25;
            vec3 sharpened = clamp(color + (color - blur) * (0.45 * amount), 0.0, 1.0);
            float luma = luminance(sharpened);
            // Деликатно осветляем белки и средние тона радужки, не выбивая глубокий зрачок
            float brightenWeight = smoothstep(0.18, 0.72, luma) * amount;
            vec3 brightened = mix(sharpened, pow(sharpened, vec3(0.84)) + vec3(0.025, 0.028, 0.032) * brightenWeight, brightenWeight * 0.85);
            return clamp(brightened, 0.0, 1.0);
        }

        // Локальный микроконтраст (Clarity)
        vec3 applyClarity(vec2 uv, vec3 color) {
            if (abs(uClarity) < 0.01) {
                return color;
            }
            vec2 d = uTexelSize * 3.0;
            vec3 blurred = (
                texture(uCameraTexture, clamp(uv + vec2( d.x,  d.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-d.x,  d.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2( d.x, -d.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-d.x, -d.y), 0.001, 0.999)).rgb
            ) * 0.25;
            float midtoneWeight = 1.0 - abs(luminance(color) * 2.0 - 1.0);
            return clamp(color + (color - blurred) * uClarity * (0.4 + 0.6 * midtoneWeight), 0.0, 1.0);
        }

        // Баланс белого (температура и оттенок)
        vec3 applyWhiteBalance(vec3 color) {
            vec3 balanced = color;
            balanced.r += uTemperature * 0.09;
            balanced.b -= uTemperature * 0.09;
            balanced.g -= uTint * 0.07;
            balanced.r += uTint * 0.035;
            balanced.b += uTint * 0.035;
            return clamp(balanced, 0.0, 1.0);
        }

        // Плёночная S-кривая контраста и матовый подъём чёрного
        vec3 applyToneCurve(vec3 color) {
            vec3 exposed = color * exp2(uExposure);
            vec3 contrasted = (exposed - 0.5) * uContrast + 0.5;
            // Подъём точки чёрного для матовых/кино-пресетов
            vec3 lifted = mix(contrasted, vec3(1.0), uBlackLift * (1.0 - clamp(contrasted, 0.0, 1.0)));
            return clamp(lifted, 0.0, 1.0);
        }

        // Раздельное тонирование теней и светов (Split Toning)
        vec3 applySplitToning(vec3 color) {
            float luma = luminance(color);
            float shadowWeight = (1.0 - smoothstep(0.0, 0.55, luma));
            float highlightWeight = smoothstep(0.45, 1.0, luma);
            vec3 toned = color + uShadowTint * shadowWeight + uHighlightTint * highlightWeight;
            return clamp(toned, 0.0, 1.0);
        }

        void main() {
            vec3 original = texture(uCameraTexture, vTexCoord).rgb;

            // Режим «До / После» — мгновенное отключение всех эффектов и ретуши
            if (uShowOriginal == 1) {
                fragColor = vec4(original, 1.0);
                return;
            }

            float faceMask = computeFaceMask(vDisplayUv);
            float eyeMask = computeEyeMask(vDisplayUv);
            float skinProb = skinLikelihood(original);

            // Если лицо не найдено (например, пейзаж или портрет вне кадра), мягкая ретушь остаётся выключенной
            float effectiveSkinMask = faceMask * skinProb * (1.0 - eyeMask * 0.90);

            // 1. Портретная ретушь (до цветокоррекции для максимально чистого результата)
            vec3 processed = applyBilateralSkinRetouch(vTexCoord, original, effectiveSkinMask);
            processed = applySkinToneCorrection(processed, effectiveSkinMask);
            processed = applyEyeBrightening(vTexCoord, processed, eyeMask);

            // 2. Если интенсивность фильтра > 0 — применяем полный конвейер цветокоррекции
            float intensity = clamp(uFilterIntensity, 0.0, 1.0);
            if (intensity > 0.001) {
                vec3 graded = applyClarity(vTexCoord, processed);
                graded = applyWhiteBalance(graded);
                graded = clamp(uColorMatrix * graded + uColorOffset, 0.0, 1.0);
                graded = applyToneCurve(graded);

                // Насыщенность
                float gray = luminance(graded);
                graded = clamp(mix(vec3(gray), graded, uSaturation), 0.0, 1.0);

                // Раздельное тонирование
                graded = applySplitToning(graded);

                // Виньетирование
                if (uVignetteStrength > 0.001) {
                    vec2 centered = (vScreenUv - 0.5) * vec2(1.0, 1.08);
                    float dist = length(centered);
                    float inner = clamp(0.75 - uVignetteSoftness * 0.45, 0.15, 0.72);
                    float vig = smoothstep(inner, inner + uVignetteSoftness, dist);
                    graded *= (1.0 - vig * uVignetteStrength);
                }

                // Органическое плёночное зерно (сильнее в полутонах и тенях)
                if (uGrainAmount > 0.001) {
                    float noise = filmHash(gl_FragCoord.xy, uTime) - 0.5;
                    float grainMask = 1.0 - pow(luminance(graded), 1.6) * 0.55;
                    graded += noise * uGrainAmount * grainMask;
                }

                processed = mix(processed, clamp(graded, 0.0, 1.0), intensity);
            }

            fragColor = vec4(clamp(processed, 0.0, 1.0), 1.0);
        }
    """.trimIndent()
}
