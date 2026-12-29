# ==============================================================================
# ProGuard / R8 Rules — ProCamera (Google Play Release AAB)
# ==============================================================================

# Сохранение номеров строк и имён исходных файлов для читаемых стектрейсов в Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# ==============================================================================
# 1. MediaPipe Tasks Vision (Face Landmarker) & Native JNI
# ==============================================================================
# Защита классов, полей и методов MediaPipe от удаления и переименования R8
-keep class com.google.mediapipe.** { *; }
-keepclassmembers class com.google.mediapipe.** { *; }
-keep interface com.google.mediapipe.** { *; }

# Сохранение синтетических лямбд и колбэков результата/ошибок Live Stream
-keepclassmembers class com.google.mediapipe.**$$ExternalSyntheticLambda* { *; }

# Сохранение Protobuf-схем, используемых графом MediaPipe внутри C++ / JNI
-keep class com.google.mediapipe.proto.** { *; }
-dontwarn com.google.mediapipe.proto.CalculatorProfileProto$CalculatorProfile
-dontwarn com.google.mediapipe.proto.GraphTemplateProto$CalculatorGraphTemplate
-keep class com.google.protobuf.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    *;
}
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageV3 {
    *;
}

# Сохранение Flogger (используется внутри MediaPipe Tasks для логирования)
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.auto.value.**

# Защита всех native-методов, вызываемых из .so библиотек через JNI
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Сохранение enum-классов MediaPipe (RunningMode, Delegate и т.д.)
-keepclassmembers enum com.google.mediapipe.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ==============================================================================
# 2. CameraX (Core, Camera2, Lifecycle, Video, View)
# ==============================================================================
# CameraX использует ServiceLoader/рефлексию для загрузки Camera2Config
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.camera2.** { *; }
-keep class androidx.camera.lifecycle.** { *; }
-keep class androidx.camera.video.** { *; }
-keep class androidx.camera.view.** { *; }
-keep class androidx.camera.extensions.** { *; }

# Сохранение реализаций CameraXConfig.Provider
-keep class * implements androidx.camera.core.CameraXConfig$Provider {
    public <init>();
    public androidx.camera.core.CameraXConfig getCameraXConfig();
}

# Сохранение метаданных провайдера для автоматической инициализации Camera2
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.core.impl.MetadataHolderService { *; }

# Подавление предупреждений для опциональных расширений/интеграций CameraX
-dontwarn androidx.camera.core.impl.**
-dontwarn androidx.camera.extensions.**

# ==============================================================================
# 3. Guava / ListenableFuture (зависимость CameraX и MediaPipe)
# ==============================================================================
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
-dontwarn com.google.common.util.concurrent.**
-dontwarn org.checkerframework.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**

# ==============================================================================
# 4. Coil (загрузка превью фото/видео в галерее)
# ==============================================================================
-keep class coil.** { *; }
-dontwarn coil.**
-dontwarn okhttp3.**
-dontwarn okio.**

# ==============================================================================
# 5. Kotlin Coroutines & Jetpack Lifecycle / Compose
# ==============================================================================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-dontwarn kotlinx.coroutines.**

# ==============================================================================
# 6. Подавление debug-логов в релизной сборке AAB
# ==============================================================================
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
