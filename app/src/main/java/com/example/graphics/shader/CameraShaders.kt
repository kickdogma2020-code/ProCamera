package com.example.graphics.shader

/**
 * Вершинный и фрагментный шейдеры GLSL ES 3.0 для живых фильтров, оптических эффектов
 * и 3D портретной ретуши в реальном времени.
 *
 * Реализованные модули:
 * - Плавная регулировка интенсивности фильтра (uFilterIntensity: 0.0..1.0)
 * - Мгновенный режим «До / После» (uShowOriginal: 0 / 1)
 * - Радиальная хроматическая аберрация R/B каналов (Винтажная оптика)
 * - Двустороннее сглаживание кожи (Bilateral + Frequency Separation)
 * - Подповерхностное рассеивание кожи (Subsurface Scattering / Фарфоровая кожа)
 * - Виртуальный 3D-софтбокс по координатам лица, носа и скул из MediaPipe
 * - Локальный микроконтраст и подсветка глаз и улыбки (Выразительный взгляд)
 * - Защита тёплых тонов кожи от холодного сдвига теней (Блокбастер Teal & Orange)
 * - Подавление жёлтых фонарей и сдвиг в сине-пурпурный неон (Cyber-Noir)
 * - Оптический софт-фильтр Black Pro-Mist (мягкий bloom в светах)
 * - Кино-ореол Kodak Vision3 Halation (красно-оранжевое свечение при luminance > 0.85)
 * - Цветовая матрица 3x3, баланс белого, кривая контраста, виньетка и динамическое зерно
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

        // Новые оптические, цветовые и 3D-портретные параметры
        uniform float uHalationStrength;
        uniform float uBloomStrength;
        uniform float uChromaticAberration;
        uniform float uSkinToneProtect;
        uniform float uYellowSuppress;
        uniform float uStudioLight3D;
        uniform float uSubsurfaceScattering;
        uniform float uSmileEnhance;

        // Координаты лица, глаз, 3D-носа и улыбки из MediaPipe Face Landmarker
        uniform int uFaceDetected;
        uniform vec2 uFaceCenter;
        uniform vec2 uFaceRadii;
        uniform float uFaceRotation;
        uniform vec2 uLeftEye;
        uniform vec2 uRightEye;
        uniform float uEyeRadius;
        uniform vec3 uNosePos;
        uniform vec2 uHeadYawPitch;
        uniform vec2 uMouthCenter;
        uniform vec2 uMouthRadii;

        // Ручные параметры ретуши
        uniform float uSkinSmoothing;
        uniform float uEyeBrightening;
        uniform float uSkinToneWarmth;

        out vec4 fragColor;

        const vec3 LUMA_WEIGHTS = vec3(0.2126, 0.7152, 0.0722);

        float luminance(vec3 c) {
            return dot(c, LUMA_WEIGHTS);
        }

        // Быстрый генератор псевдослучайного шума для плёночного зерна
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

            float cbMask = smoothstep(0.26, 0.33, cb) * (1.0 - smoothstep(0.49, 0.56, cb));
            float crMask = smoothstep(0.48, 0.54, cr) * (1.0 - smoothstep(0.69, 0.77, cr));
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
            return 1.0 - smoothstep(0.50, 1.18, ellipseDist);
        }

        // Мягкая маска области глаз
        float computeEyeMask(vec2 uv) {
            if (uFaceDetected == 0) {
                return 0.0;
            }
            float r = max(uEyeRadius, 0.015);
            float dLeft = length((uv - uLeftEye) / vec2(r * 1.40, r * 0.90));
            float dRight = length((uv - uRightEye) / vec2(r * 1.40, r * 0.90));
            float leftMask = 1.0 - smoothstep(0.32, 1.08, dLeft);
            float rightMask = 1.0 - smoothstep(0.32, 1.08, dRight);
            return clamp(max(leftMask, rightMask), 0.0, 1.0);
        }

        // Мягкая эллиптическая маска области улыбки/губ по координатам MediaPipe
        float computeMouthMask(vec2 uv) {
            if (uFaceDetected == 0) {
                return 0.0;
            }
            vec2 delta = uv - uMouthCenter;
            float c = cos(-uFaceRotation);
            float s = sin(-uFaceRotation);
            vec2 rotated = vec2(delta.x * c - delta.y * s, delta.x * s + delta.y * c);
            vec2 safeRadii = max(uMouthRadii, vec2(0.025, 0.014));
            float dist = length(rotated / safeRadii);
            return 1.0 - smoothstep(0.35, 1.15, dist);
        }

        // Радиальная хроматическая аберрация R/B каналов (Винтажная оптика)
        vec3 sampleWithChromaticAberration(vec2 uv, vec2 screenUv, float amount) {
            if (amount < 0.005) {
                return texture(uCameraTexture, uv).rgb;
            }
            vec2 fromCenter = screenUv - vec2(0.5);
            float radialDist = length(fromCenter);
            // Сдвиг усиливается квадратично к углам и краям кадра, центр остаётся резким
            vec2 shift = fromCenter * (radialDist * radialDist) * (0.014 * amount);
            vec2 rUv = clamp(uv + shift, vec2(0.001), vec2(0.999));
            vec2 bUv = clamp(uv - shift, vec2(0.001), vec2(0.999));
            float r = texture(uCameraTexture, rUv).r;
            float g = texture(uCameraTexture, uv).g;
            float b = texture(uCameraTexture, bUv).b;
            return vec3(r, g, b);
        }

        // Двусторонний фильтр (Bilateral) с сохранением микрофактуры кожи (Frequency Separation)
        vec3 applyBilateralSkinRetouch(vec2 uv, vec3 baseColor, float maskStrength) {
            float strength = clamp(uSkinSmoothing * maskStrength, 0.0, 1.0);
            if (strength < 0.01) {
                return baseColor;
            }

            float baseLuma = luminance(baseColor);
            vec2 stepSize = uTexelSize * (2.6 + strength * 2.2);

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
            vec3 highFreq = baseColor - lowFreq;
            float detailRetention = mix(0.45, 0.22, strength);
            vec3 reconstructed = lowFreq + highFreq * detailRetention;

            reconstructed = mix(reconstructed, reconstructed * 1.035 + vec3(0.008, 0.005, 0.002), strength * 0.45);
            return mix(baseColor, clamp(reconstructed, 0.0, 1.0), strength);
        }

        // Подповерхностное рассеивание (Subsurface Scattering / Фарфоровая кожа)
        // Добавляет мягкое тёплое внутреннее свечение в зоне лица, полностью сохраняя микротекстуру
        vec3 applySubsurfaceScattering(vec2 uv, vec3 color, float skinMask) {
            float strength = clamp(uSubsurfaceScattering * skinMask, 0.0, 1.0);
            if (strength < 0.01) {
                return color;
            }
            vec2 r = uTexelSize * 6.5;
            vec3 scatter = (
                texture(uCameraTexture, clamp(uv + vec2( r.x,  0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-r.x,  0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2( 0.0,  r.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2( 0.0, -r.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2( r.x * 0.7,  r.y * 0.7), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-r.x * 0.7,  r.y * 0.7), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2( r.x * 0.7, -r.y * 0.7), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-r.x * 0.7, -r.y * 0.7), 0.001, 0.999)).rgb
            ) * 0.125;

            // Красный канал рассеивается в коже глубже зелёного и синего
            vec3 warmTint = vec3(1.08, 0.96, 0.91);
            vec3 sssGlow = scatter * warmTint;
            // Выделяем границу света и тени на коже (средние тона дают наиболее естественный эффект)
            float luma = luminance(color);
            float midWeight = smoothstep(0.15, 0.55, luma) * (1.0 - smoothstep(0.82, 0.99, luma));
            // Переносим только тёплую хроматическую/яркостную энергию рассеяния без затирания резкости
            vec3 detail = color - scatter;
            vec3 glowing = mix(color, sssGlow + detail * 0.88 + vec3(0.035, 0.016, 0.012), strength * (0.28 + 0.34 * midWeight));
            return clamp(glowing, 0.0, 1.0);
        }

        // Виртуальный 3D-софтбокс по координатам лица, носа и повороту головы из MediaPipe
        vec3 applyStudioLight3D(vec3 color, vec2 displayUv, float faceMask) {
            if (uStudioLight3D < 0.01 || uFaceDetected == 0 || faceMask < 0.01) {
                return color;
            }
            vec2 safeRadii = max(uFaceRadii, vec2(0.06));
            // Нормализованный вектор от центра лица к текущему пикселю с учётом кончика носа
            vec2 p = (displayUv - mix(uFaceCenter, uNosePos.xy, 0.35)) / safeRadii;
            float r2 = dot(p, p);
            float nz = sqrt(max(1.0 - clamp(r2 * 0.82, 0.0, 0.98), 0.04));

            // Приближённая 3D-нормаль поверхности лица с учётом поворота головы
            vec3 normal = normalize(vec3(p.x + uHeadYawPitch.x * 0.45, -p.y - uHeadYawPitch.y * 0.30, nz));

            // Направленный студийный ключ-софтбокс (сверху-сбоку под 45°)
            vec3 keyLightDir = normalize(vec3(-0.55, 0.42, 0.72));
            // Деликатный контровой свет для объёма скул с противоположной стороны
            vec3 rimLightDir = normalize(vec3(0.68, 0.18, 0.71));
            vec3 viewDir = vec3(0.0, 0.0, 1.0);

            float ndl = max(dot(normal, keyLightDir), 0.0);
            float wrapDiffuse = max((dot(normal, keyLightDir) + 0.35) / 1.35, 0.0);
            vec3 halfVec = normalize(keyLightDir + viewDir);
            float specular = pow(max(dot(normal, halfVec), 0.0), 18.0);
            float rim = pow(max(1.0 - normal.z, 0.0), 2.2) * max(dot(normal, rimLightDir), 0.0);

            // Мягкий светотеневой рисунок: лёгкое высветление освещённой скулы и деликатное затемнение теневой
            float shadeGain = mix(0.84, 1.22, wrapDiffuse);
            float strength = clamp(uStudioLight3D * faceMask, 0.0, 1.0);

            vec3 lit = color * mix(1.0, shadeGain, strength);
            // Тёплый блик софтбокса на скулах и переносице
            lit += vec3(0.11, 0.095, 0.075) * specular * strength * (0.45 + 0.55 * ndl);
            // Холодноватый студийный контровой ободок по контуру лица
            lit += vec3(0.05, 0.06, 0.085) * rim * strength;
            return clamp(lit, 0.0, 1.0);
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
            float luma = luminance(target);
            target = mix(target, target * 0.96, smoothstep(0.78, 0.96, luma) * amount * 0.35);
            return clamp(target, 0.0, 1.0);
        }

        // Осветление глаз и локальное повышение микроконтраста улыбки/взгляда
        vec3 applyEyeAndSmileEnhancement(vec2 uv, vec3 color, float eyeMask, float mouthMask) {
            float eyeAmt = clamp((uEyeBrightening + uSmileEnhance * 0.35) * eyeMask, 0.0, 1.0);
            float smileAmt = clamp(uSmileEnhance * mouthMask, 0.0, 1.0);
            if (eyeAmt < 0.01 && smileAmt < 0.01) {
                return color;
            }
            vec2 px = uTexelSize * 1.45;
            vec3 blur = (
                texture(uCameraTexture, clamp(uv + vec2( px.x, 0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(-px.x, 0.0), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(0.0,  px.y), 0.001, 0.999)).rgb +
                texture(uCameraTexture, clamp(uv + vec2(0.0, -px.y), 0.001, 0.999)).rgb
            ) * 0.25;

            vec3 result = color;
            if (eyeAmt >= 0.01) {
                vec3 sharpened = clamp(result + (result - blur) * (0.55 * eyeAmt), 0.0, 1.0);
                float luma = luminance(sharpened);
                float brightenWeight = smoothstep(0.18, 0.72, luma) * eyeAmt;
                result = mix(
                    sharpened,
                    pow(sharpened, vec3(0.84)) + vec3(0.025, 0.028, 0.032) * brightenWeight,
                    brightenWeight * 0.85
                );
            }
            if (smileAmt >= 0.01) {
                vec3 smileSharp = clamp(result + (result - blur) * (0.48 * smileAmt), 0.0, 1.0);
                float luma = luminance(smileSharp);
                // Мягкое осветление зубов и свежесть оттенка губ без неестественного пересвета
                float toothLift = smoothstep(0.42, 0.86, luma) * smileAmt;
                result = clamp(smileSharp + vec3(0.028, 0.028, 0.032) * toothLift, 0.0, 1.0);
            }
            return clamp(result, 0.0, 1.0);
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

        // Подавление паразитного жёлтого оттенка уличных фонарей (Cyber-Noir)
        vec3 applyYellowSuppression(vec3 color) {
            if (uYellowSuppress < 0.01) {
                return color;
            }
            // Жёлтый/натриевый оттенок: высокий R и G при низком B
            float minRG = min(color.r, color.g);
            float yellowAmount = clamp((minRG - color.b) * 2.4, 0.0, 1.0) * smoothstep(0.18, 0.55, luminance(color));
            float mask = yellowAmount * uYellowSuppress;
            // Переводим натриевые фонари в холодный сине-пурпурный неон
            vec3 neonTarget = vec3(
                color.r * 0.72 + color.g * 0.20,
                color.g * 0.52 + color.b * 0.45,
                max(color.b, minRG * 0.92) * 1.15
            );
            return clamp(mix(color, neonTarget, mask * 0.88), 0.0, 1.0);
        }

        // Плёночная S-кривая контраста и матовый подъём чёрного
        vec3 applyToneCurve(vec3 color) {
            vec3 exposed = color * exp2(uExposure);
            vec3 contrasted = (exposed - 0.5) * uContrast + 0.5;
            vec3 lifted = mix(contrasted, vec3(1.0), uBlackLift * (1.0 - clamp(contrasted, 0.0, 1.0)));
            return clamp(lifted, 0.0, 1.0);
        }

        // Раздельное тонирование с защитой естественного тона кожи (Teal & Orange)
        vec3 applySplitToning(vec3 color, float rawSkinProb) {
            float luma = luminance(color);
            float shadowWeight = 1.0 - smoothstep(0.0, 0.55, luma);
            float highlightWeight = smoothstep(0.45, 1.0, luma);
            float protect = clamp(uSkinToneProtect * rawSkinProb, 0.0, 1.0);
            // Для кожи ослабляем холодный сдвиг теней и сохраняем тёплое сияние
            vec3 safeShadow = mix(uShadowTint, vec3(0.02, 0.005, -0.01), protect * 0.88);
            vec3 toned = color + safeShadow * shadowWeight + uHighlightTint * highlightWeight;
            return clamp(toned, 0.0, 1.0);
        }

        // Оптический софт-фильтр Black Pro-Mist (мягкий bloom в светах с сохранением глубины теней)
        vec3 applyProMistBloom(vec2 uv, vec3 color) {
            if (uBloomStrength < 0.01) {
                return color;
            }
            vec2 r1 = uTexelSize * 5.0;
            vec2 r2 = uTexelSize * 12.0;
            vec3 bloomSum = vec3(0.0);
            vec2 dirs[8];
            dirs[0] = vec2( 1.0,  0.0);
            dirs[1] = vec2(-1.0,  0.0);
            dirs[2] = vec2( 0.0,  1.0);
            dirs[3] = vec2( 0.0, -1.0);
            dirs[4] = vec2( 0.707,  0.707);
            dirs[5] = vec2(-0.707,  0.707);
            dirs[6] = vec2( 0.707, -0.707);
            dirs[7] = vec2(-0.707, -0.707);

            for (int i = 0; i < 8; i++) {
                vec3 s1 = texture(uCameraTexture, clamp(uv + dirs[i] * r1, 0.001, 0.999)).rgb;
                vec3 s2 = texture(uCameraTexture, clamp(uv + dirs[i] * r2, 0.001, 0.999)).rgb;
                float w1 = smoothstep(0.60, 0.96, luminance(s1));
                float w2 = smoothstep(0.66, 0.98, luminance(s2));
                bloomSum += s1 * w1 * 0.62 + s2 * w2 * 0.38;
            }
            vec3 bloom = bloomSum * 0.125;
            // Режим Screen для мягкого свечения без подъёма глубоких теней
            float shadowGuard = smoothstep(0.06, 0.35, luminance(color));
            vec3 screened = 1.0 - (1.0 - color) * (1.0 - bloom * (uBloomStrength * 0.55 * (0.45 + 0.55 * shadowGuard)));
            return clamp(screened, 0.0, 1.0);
        }

        // Кино-ореол Kodak Vision3 Halation (красно-оранжевое свечение при luminance > 0.85)
        vec3 applyHalation(vec2 uv, vec3 color) {
            if (uHalationStrength < 0.01) {
                return color;
            }
            vec2 r1 = uTexelSize * 6.0;
            vec2 r2 = uTexelSize * 14.0;
            vec3 haloEnergy = vec3(0.0);
            vec2 dirs[8];
            dirs[0] = vec2( 1.0,  0.0);
            dirs[1] = vec2(-1.0,  0.0);
            dirs[2] = vec2( 0.0,  1.0);
            dirs[3] = vec2( 0.0, -1.0);
            dirs[4] = vec2( 0.707,  0.707);
            dirs[5] = vec2(-0.707,  0.707);
            dirs[6] = vec2( 0.707, -0.707);
            dirs[7] = vec2(-0.707, -0.707);

            for (int i = 0; i < 8; i++) {
                vec3 s1 = texture(uCameraTexture, clamp(uv + dirs[i] * r1, 0.001, 0.999)).rgb;
                vec3 s2 = texture(uCameraTexture, clamp(uv + dirs[i] * r2, 0.001, 0.999)).rgb;
                float h1 = smoothstep(0.84, 0.99, luminance(s1));
                float h2 = smoothstep(0.86, 1.00, luminance(s2));
                haloEnergy += (h1 * 0.65 + h2 * 0.35) * vec3(1.0);
            }
            float energy = haloEnergy.r * 0.125;
            vec3 halationTint = vec3(1.0, 0.28, 0.08);
            // Мягко добавляем красно-оранжевый ореол вокруг пересветов и лампочек
            return clamp(color + halationTint * energy * uHalationStrength * 0.78, 0.0, 1.0);
        }

        void main() {
            vec3 original = texture(uCameraTexture, vTexCoord).rgb;

            // Режим «До / После» — мгновенное отключение всех эффектов и ретуши
            if (uShowOriginal == 1) {
                fragColor = vec4(original, 1.0);
                return;
            }

            float intensity = clamp(uFilterIntensity, 0.0, 1.0);

            // Оптическое смещение R/B каналов (Хроматическая аберрация) применяется пропорционально интенсивности
            vec3 baseColor = sampleWithChromaticAberration(vTexCoord, vScreenUv, uChromaticAberration * intensity);

            float faceMask = computeFaceMask(vDisplayUv);
            float eyeMask = computeEyeMask(vDisplayUv);
            float mouthMask = computeMouthMask(vDisplayUv);
            float skinProb = skinLikelihood(baseColor);

            float effectiveSkinMask = faceMask * skinProb * (1.0 - eyeMask * 0.90) * (1.0 - mouthMask * 0.85);

            // 1. Портретная ретушь (до цветокоррекции для максимально естественного результата)
            vec3 processed = applyBilateralSkinRetouch(vTexCoord, baseColor, effectiveSkinMask);
            processed = applySkinToneCorrection(processed, effectiveSkinMask);
            processed = applyEyeAndSmileEnhancement(vTexCoord, processed, eyeMask, mouthMask);

            // 2. Полный конвейер цветокоррекции, оптики и 3D-света
            if (intensity > 0.001) {
                vec3 graded = processed;
                graded = applySubsurfaceScattering(vTexCoord, graded, effectiveSkinMask);
                graded = applyStudioLight3D(graded, vDisplayUv, faceMask);
                graded = applyClarity(vTexCoord, graded);
                graded = applyWhiteBalance(graded);
                graded = applyYellowSuppression(graded);

                // При защите кожи (Teal & Orange) слегка удерживаем исходное тепло скинтона
                vec3 matrixColored = clamp(uColorMatrix * graded + uColorOffset, 0.0, 1.0);
                if (uSkinToneProtect > 0.01) {
                    float protectWeight = clamp(uSkinToneProtect * skinProb, 0.0, 1.0);
                    vec3 warmSkin = clamp(graded * vec3(1.04, 1.01, 0.96), 0.0, 1.0);
                    graded = mix(matrixColored, warmSkin, protectWeight * 0.48);
                } else {
                    graded = matrixColored;
                }

                graded = applyToneCurve(graded);

                // Насыщенность
                float gray = luminance(graded);
                graded = clamp(mix(vec3(gray), graded, uSaturation), 0.0, 1.0);

                // Раздельное тонирование с защитой кожи
                graded = applySplitToning(graded, skinProb);

                // Оптический Bloom (Black Pro-Mist) и кино-ореол (Kodak Vision3 Halation)
                graded = applyProMistBloom(vTexCoord, graded);
                graded = applyHalation(vTexCoord, graded);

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
