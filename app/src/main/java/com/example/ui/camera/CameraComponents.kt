package com.example.ui.camera

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.domain.model.CameraFilter
import com.example.domain.model.CaptureMode
import com.example.domain.model.CapturedMedia
import com.example.domain.model.FilterCategory
import com.example.domain.model.RetouchParams
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCharcoal
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioGlassPanel
import com.example.ui.theme.StudioIvory
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioRecordingRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Сетка композиции «правило третей» 3x3 поверх видоискателя.
 */
@Composable
fun CompositionGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val lineColor = Color.White.copy(alpha = 0.28f)
        val stroke = 1.dp.toPx()

        val thirdW = size.width / 3f
        val thirdH = size.height / 3f

        drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = stroke)
        drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = stroke)
    }
}

/**
 * Кнопка удержания «До / После» для мгновенного сравнения с оригиналом без фильтра и ретуши.
 */
@Composable
fun BeforeAfterHoldButton(
    isShowingOriginal: Boolean,
    onHoldChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (isShowingOriginal) StudioAmber else StudioGlassPanel,
        label = "before_after_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isShowingOriginal) StudioObsidian else StudioIvory,
        label = "before_after_fg"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(24.dp))
            .background(bgColor)
            .border(1.dp, if (isShowingOriginal) StudioAmber else Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHoldChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onHoldChange(false)
                        }
                    }
                )
            }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("before_after_button"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Compare,
                contentDescription = stringResource(R.string.before_after_label),
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(if (isShowingOriginal) R.string.before_label else R.string.before_after_label),
                style = MaterialTheme.typography.labelMedium,
                color = contentColor
            )
        }
    }
}

/**
 * Переключатель категорий и горизонтальная карусель всех 18 фильтров.
 */
@Composable
fun FilterBrowserPanel(
    categories: List<FilterCategory>,
    selectedCategory: FilterCategory,
    filters: List<CameraFilter>,
    selectedFilter: CameraFilter,
    onSelectCategory: (FilterCategory) -> Unit,
    onSelectFilter: (CameraFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Категории фильтров
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(categories, key = { it.id }) { category ->
                val selected = category == selectedCategory
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) Color.Black.copy(alpha = 0.68f)
                            else Color.Black.copy(alpha = 0.42f)
                        )
                        .border(
                            width = if (selected) 1.dp else 0.5.dp,
                            color = if (selected) StudioAmber.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onSelectCategory(category) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("category_${category.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = category.titleRu,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) StudioAmber else Color.White.copy(alpha = 0.90f),
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Горизонтальная карусель пресетов выбранной категории
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filters, key = { it.id }) { filter ->
                FilterSwatchItem(
                    filter = filter,
                    isSelected = filter.id == selectedFilter.id,
                    onClick = { onSelectFilter(filter) }
                )
            }
        }
    }
}

@Composable
private fun FilterSwatchItem(
    filter: CameraFilter,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) StudioAmber else Color.White.copy(alpha = 0.2f),
        label = "swatch_border"
    )
    val swatchColors = filterPreviewGradient(filter.id)

    Column(
        modifier = Modifier
            .width(84.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .testTag("filter_item_${filter.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(swatchColors))
                .border(
                    width = if (isSelected) 2.5.dp else 1.dp,
                    color = borderColor,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(StudioIvory)
                )
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = filter.nameRu,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = if (isSelected) StudioAmber else StudioIvory.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Компактная панель ручной настройки портретной ретуши в реальном времени.
 */
@Composable
fun PortraitRetouchPanel(
    retouch: RetouchParams,
    faceDetected: Boolean,
    onSkinSmoothingChange: (Float) -> Unit,
    onEyeBrighteningChange: (Float) -> Unit,
    onSkinToneWarmthChange: (Float) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        color = StudioCharcoal.copy(alpha = 0.94f),
        border = androidx.compose.foundation.BorderStroke(1.dp, StudioOutline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = StudioAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.retouch_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioIvory
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (faceDetected) StudioEmerald else Color.Gray)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(if (faceDetected) R.string.face_detected else R.string.face_not_detected),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (faceDetected) StudioEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onReset,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retouch_reset_button")
                ) {
                    Text(
                        text = "Сброс",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioAmber
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("retouch_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть ретушь",
                        tint = StudioIvory,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            RetouchSliderRow(
                label = stringResource(R.string.retouch_smoothing),
                value = retouch.skinSmoothing,
                onValueChange = onSkinSmoothingChange,
                tag = "retouch_smoothing_slider"
            )
            RetouchSliderRow(
                label = stringResource(R.string.retouch_eyes),
                value = retouch.eyeBrightening,
                onValueChange = onEyeBrighteningChange,
                tag = "retouch_eyes_slider"
            )
            RetouchSliderRow(
                label = stringResource(R.string.retouch_tone),
                value = retouch.skinToneWarmth,
                onValueChange = onSkinToneWarmthChange,
                tag = "retouch_tone_slider"
            )
        }
    }
}

@Composable
private fun RetouchSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = StudioIvory.copy(alpha = 0.85f),
            modifier = Modifier.width(126.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..1f,
            modifier = Modifier
                .weight(1f)
                .testTag(tag),
            colors = SliderDefaults.colors(
                thumbColor = StudioAmber,
                activeTrackColor = StudioAmber,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            )
        )
        Text(
            text = "${(value * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = StudioAmber,
            textAlign = TextAlign.End,
            modifier = Modifier.width(38.dp)
        )
    }
}

/**
 * Анимированная кнопка затвора: белый круг для фото, красный круг/квадрат при записи видео.
 */
@Composable
fun ShutterButton(
    captureMode: CaptureMode,
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording -> 30.dp
            captureMode == CaptureMode.VIDEO -> 56.dp
            else -> 60.dp
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "shutter_inner_size"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 30.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "shutter_corner"
    )
    val innerColor by animateColorAsState(
        targetValue = if (captureMode == CaptureMode.VIDEO || isRecording) StudioRecordingRed else StudioIvory,
        label = "shutter_color"
    )

    Box(
        modifier = modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.5.dp, StudioIvory.copy(alpha = if (enabled) 0.95f else 0.45f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor.copy(alpha = if (enabled) 1f else 0.5f))
        )
    }
}

/**
 * Круглая миниатюра последнего снятого фото или видео (Coil / MediaMetadataRetriever).
 */
@Composable
fun LatestMediaThumbnail(
    media: CapturedMedia?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val videoThumb by produceState<Bitmap?>(initialValue = null, key1 = media?.uri, key2 = media?.isVideo) {
        value = if (media?.isVideo == true) {
            loadVideoFrame(context.contentResolver, media.uri)
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(StudioCharcoal)
            .border(1.5.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            .clickable(enabled = media != null, onClick = onClick)
            .testTag("gallery_thumbnail_button"),
        contentAlignment = Alignment.Center
    ) {
        when {
            media == null -> {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Нет сохранённых кадров",
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp)
                )
            }

            media.isVideo && videoThumb != null -> {
                Image(
                    bitmap = videoThumb!!.asImageBitmap(),
                    contentDescription = "Последнее видео",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(18.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        .padding(2.dp)
                )
            }

            media.isVideo -> {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = "Последнее видео",
                    tint = StudioAmber,
                    modifier = Modifier.size(24.dp)
                )
            }

            else -> {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(media.uri)
                        .crossfade(true)
                        .build(),
                    contentDescription = "Последнее фото",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/**
 * Кнопка смены объектива с плавной анимацией поворота на 180°.
 */
@Composable
fun CameraSwitchButton(
    isFrontCamera: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rotation by animateFloatAsState(
        targetValue = if (isFrontCamera) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "camera_switch_rotation"
    )

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(StudioGlassPanel)
            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
            .testTag("switch_camera_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Cameraswitch,
            contentDescription = "Сменить камеру",
            tint = StudioIvory.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier
                .size(24.dp)
                .rotate(rotation)
        )
    }
}

private suspend fun loadVideoFrame(
    contentResolver: android.content.ContentResolver,
    uri: Uri
): Bitmap? = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            retriever.setDataSource(pfd.fileDescriptor)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    } catch (_: Throwable) {
        null
    } finally {
        try {
            retriever.release()
        } catch (_: Throwable) {
        }
    }
}

/**
 * Визуальная палитра-миниатюра для каждого из 18 фильтров в карусели.
 */
private fun filterPreviewGradient(filterId: String): List<Color> = when (filterId) {
    "original" -> listOf(Color(0xFF8E939E), Color(0xFF424650))
    "studio_light" -> listOf(Color(0xFFFFF4E6), Color(0xFFCBB29E))
    "natural_retouch" -> listOf(Color(0xFFF3D5C1), Color(0xFFB58D7A))
    "gloss" -> listOf(Color(0xFFF8E1EA), Color(0xFF9C7B96))
    "fashion_matte" -> listOf(Color(0xFFD9C7BD), Color(0xFF7D6B68))
    "kodak_gold_200" -> listOf(Color(0xFFF4C553), Color(0xFF9A5B25))
    "fujifilm_velvia" -> listOf(Color(0xFF2FA36B), Color(0xFF275C9C))
    "cinema_35mm" -> listOf(Color(0xFFE08C4B), Color(0xFF1F5D6B))
    "archive_grain" -> listOf(Color(0xFFC4A77D), Color(0xFF5D4C3E))
    "leica_monochrome" -> listOf(Color(0xFFE8E8E8), Color(0xFF2A2A2E))
    "noir" -> listOf(Color(0xFF6B6E75), Color(0xFF0A0A0D))
    "silver_age" -> listOf(Color(0xFFDCD3C2), Color(0xFF4E473D))
    "golden_hour" -> listOf(Color(0xFFFFB347), Color(0xFFC85A32))
    "scandinavia" -> listOf(Color(0xFFD8E7F2), Color(0xFF7B93A8))
    "tokyo_neon" -> listOf(Color(0xFFFF4DA6), Color(0xFF00D4FF))
    "warm_sand" -> listOf(Color(0xFFE5C8A3), Color(0xFF9C7351))
    "cold_chrome" -> listOf(Color(0xFFB8CAD6), Color(0xFF3E5566))
    "cross_process" -> listOf(Color(0xFFD9F05B), Color(0xFF1B7A6F))
    "halation_vision3" -> listOf(Color(0xFFFF6E3B), Color(0xFF282032))
    "pro_mist" -> listOf(Color(0xFFFFEED6), Color(0xFF5D5361))
    "classic_chrome" -> listOf(Color(0xFFAAB4BC), Color(0xFF2B353D))
    "blockbuster_teal_orange" -> listOf(Color(0xFFEB8A3E), Color(0xFF145966))
    "old_money" -> listOf(Color(0xFFE8DAC6), Color(0xFF7D6E5C))
    "cyber_noir" -> listOf(Color(0xFFB36BFF), Color(0xFF0E2A4D))
    "vintage_aberration" -> listOf(Color(0xFFFF5C5C), Color(0xFF3E6CFF))
    "studio_3d_light" -> listOf(Color(0xFFFFF2DB), Color(0xFF3C4352))
    "porcelain_sss" -> listOf(Color(0xFFFFDDD2), Color(0xFFC48C82))
    "expressive_gaze" -> listOf(Color(0xFFEAF6FF), Color(0xFF4F6B7A))
    else -> listOf(Color(0xFF666A73), Color(0xFF2C2F36))
}
