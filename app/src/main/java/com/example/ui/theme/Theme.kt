package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ProCameraDarkColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = StudioObsidian,
    primaryContainer = StudioAmberDim,
    onPrimaryContainer = StudioIvory,
    secondary = StudioIvory,
    onSecondary = StudioObsidian,
    secondaryContainer = StudioSurfaceHigh,
    onSecondaryContainer = StudioIvory,
    tertiary = StudioRecordingRed,
    onTertiary = Color.White,
    background = StudioObsidian,
    onBackground = StudioIvory,
    surface = StudioCharcoal,
    onSurface = StudioIvory,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = StudioSlate,
    outline = StudioOutline,
    outlineVariant = Color(0xFF23232A),
    error = StudioRecordingRed,
    onError = Color.White
)

private val ProCameraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

/**
 * Тёмная студийная тема Material 3, активная по умолчанию для корректной оценки цветов кадра.
 */
@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ProCameraDarkColorScheme,
        typography = Typography,
        shapes = ProCameraShapes,
        content = content
    )
}
