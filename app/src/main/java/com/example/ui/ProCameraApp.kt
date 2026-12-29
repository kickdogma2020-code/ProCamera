package com.example.ui

import androidx.compose.animation.Crossfade
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.presentation.camera.CameraViewModel
import com.example.ui.camera.CameraScreen
import com.example.ui.permissions.PermissionsGate
import com.example.ui.preview.PreviewScreen

/**
 * Корневой навигационный контейнер приложения:
 * PermissionsGate -> CameraScreen <-> PreviewScreen.
 */
@Composable
fun ProCameraApp(
    viewModel: CameraViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    PermissionsGate { hasAudioPermission ->
        Crossfade(
            targetState = state.previewMedia,
            label = "camera_preview_transition"
        ) { mediaToPreview ->
            if (mediaToPreview != null) {
                PreviewScreen(
                    media = mediaToPreview,
                    onBack = viewModel::closePreview,
                    onDelete = viewModel::deleteMedia
                )
            } else {
                CameraScreen(
                    viewModel = viewModel,
                    hasAudioPermission = hasAudioPermission
                )
            }
        }
    }
}
