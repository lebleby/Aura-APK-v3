package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.data.AuraPlaylist
import com.example.data.AuraThemeType
import com.example.data.AuraTrackRef
import com.example.data.DownloadProgressState
import com.example.data.DownloadTaskItem
import com.example.data.DownloadedMediaItem
import com.example.data.LibrarySortOption
import com.example.data.MediaType
import com.example.data.UriSchemeMode
import com.example.data.VideoResolutionOption
import com.example.data.YouTubeTrackResult
import com.example.player.AuraSleepTimerFormatter
import com.example.player.EqualizerPreset
import com.example.player.EqualizerUiState
import com.example.player.NowPlayingState
import com.example.player.PlaybackSourceType
import com.example.player.SleepTimerUiState
import com.example.ui.theme.LocalAuraThemeExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Süre ve dosya boyutu biçimlendirme yardımcı işlevleri.
 */
object AuraFormatters {
    /**
     * Saniye cinsinden süreyi mm:ss veya hh:mm:ss formatına dönüştürür.
     */
    fun formatDurationSeconds(seconds: Long): String {
        if (seconds <= 0L) return "0:00"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    /**
     * Milisaniye cinsinden süreyi okunabilir zaman metnine çevirir.
     */
    fun formatDurationMs(ms: Long): String = formatDurationSeconds((ms / 1000L).coerceAtLeast(0L))

    /**
     * Bayt cinsinden dosya boyutunu KB veya MB olarak biçimlendirir.
     */
    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }
}

/**
 * Favori durumuna göre kırmızı dolu kalp veya boş kalp ikonu çizen erişilebilir düğme.
 */
@Composable
fun FavoriteHeartButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTagValue: String? = null
) {
    val heartColor = LocalAuraThemeExtras.current.favoriteHeartColor
    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (testTagValue != null) Modifier.testTag(testTagValue) else Modifier)
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = stringResource(R.string.favorite_toggle),
            tint = if (isFavorite) heartColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Küçültülmüş albüm kapağı bitmap'inden canlı ağırlıklı baskın rengi hesaplar.
 */
private fun extractDominantColorFromBitmap(bitmap: Bitmap): Color? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null

    val stepX = (width / 12).coerceAtLeast(1)
    val stepY = (height / 12).coerceAtLeast(1)
    var totalWeight = 0.0
    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    val hsv = FloatArray(3)

    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha >= 128) {
                android.graphics.Color.colorToHSV(pixel, hsv)
                val sat = hsv[1]
                val brightness = hsv[2]
                // Çok karanlık/çok soluk pikselleri bastırıp canlı tonlara öncelik ver
                val weight = if (brightness in 0.12f..0.95f) {
                    (0.25 + sat * 2.2)
                } else {
                    0.15
                }
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                sumR += r * weight
                sumG += g * weight
                sumB += b * weight
                totalWeight += weight
            }
            x += stepX
        }
        y += stepY
    }

    if (totalWeight <= 0.0) return null
    val avgR = (sumR / totalWeight).toInt().coerceIn(0, 255)
    val avgG = (sumG / totalWeight).toInt().coerceIn(0, 255)
    val avgB = (sumB / totalWeight).toInt().coerceIn(0, 255)
    return Color(red = avgR, green = avgG, blue = avgB)
}

/**
 * Tüm alt ekranların üzerinde siyah kutu veya kenarlık olmadan yüzen tam şeffaf Mini Oynatıcı çubuğu.
 * Arka plan rengi, karanlık örtü veya gölge uygulanmaz; metin ve ikonlar doğrudan içeriğin üzerinde yüzer.
 */
@Composable
fun FloatingMiniPlayerBar(
    state: NowPlayingState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onSeekTo: (Long) -> Unit = {},
    backdropLayer: GraphicsLayer? = null,
    backdropRootOrigin: Offset = Offset.Zero
) {
    val track = state.activeTrack ?: return
    val duration = state.durationMs.coerceAtLeast(0L)
    val progressFraction = if (duration > 0L) {
        (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val context = LocalContext.current
    val fallbackDominant = MaterialTheme.colorScheme.primary
    var rawDominantColor by remember(track.key) { mutableStateOf<Color?>(null) }

    LaunchedEffect(track.thumbnailUrl) {
        val url = track.thumbnailUrl
        if (url.isNullOrBlank()) {
            rawDominantColor = null
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request)
                if (result is SuccessResult) {
                    val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                    if (bmp != null) {
                        withContext(Dispatchers.Default) {
                            extractDominantColorFromBitmap(bmp)
                        }
                    } else null
                } else null
            }.getOrNull()
        }
        rawDominantColor = computed
    }

    val animatedDominantColor by animateColorAsState(
        targetValue = rawDominantColor ?: fallbackDominant,
        animationSpec = tween(durationMillis = 450),
        label = "miniPlayerDominantColor"
    )

    val isLightTheme = LocalAuraThemeExtras.current.themeType == AuraThemeType.LIGHT
    val supportsHardwareBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Kutu veya kenarlık olmadan okunabilirlik için yalnızca ince metin gölgesi
    val textShadow = if (isLightTheme) {
        Shadow(color = Color.White.copy(alpha = 0.85f), offset = Offset(0f, 1f), blurRadius = 6f)
    } else {
        Shadow(color = Color.Black.copy(alpha = 0.78f), offset = Offset(0f, 1.5f), blurRadius = 8f)
    }

    var cumulativeDragY by remember { mutableFloatStateOf(0f) }
    var miniPlayerRootOrigin by remember { mutableStateOf(Offset.Zero) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                miniPlayerRootOrigin = coords.positionInRoot()
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .pointerInput(track.key) {
                detectVerticalDragGestures(
                    onDragStart = { cumulativeDragY = 0f },
                    onVerticalDrag = { _, dragAmount -> cumulativeDragY += dragAmount },
                    onDragEnd = {
                        if (cumulativeDragY < -36f) {
                            onOpenNowPlaying()
                        }
                        cumulativeDragY = 0f
                    },
                    onDragCancel = { cumulativeDragY = 0f }
                )
            }
            .clickable(onClick = onOpenNowPlaying)
            .testTag("floating_mini_player"),
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Doğrudan arkadaki içeriğe uygulanan sıfır renkli, kenarlıksız bulanık cam katmanı
            if (supportsHardwareBlur && backdropLayer != null) {
                val offsetInBackdrop = miniPlayerRootOrigin - backdropRootOrigin
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = BlurEffect(
                                radiusX = 18.dp.toPx(),
                                radiusY = 18.dp.toPx(),
                                edgeTreatment = TileMode.Clamp
                            )
                        }
                        .drawBehind {
                            translate(left = -offsetInBackdrop.x, top = -offsetInBackdrop.y) {
                                drawLayer(backdropLayer)
                            }
                        }
                )
            }

            // Metin ve simgelerin okunabilirliğini sağlayan yarı saydam koyu örtü (cam efektini korur)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.3f))
            )

            // Ön plan içeriği (hiçbir kutu/arka plan rengi olmadan doğrudan yüzen kapak, metin ve denetimler)
            Column(modifier = Modifier.fillMaxWidth()) {
                if (state.isBuffering && duration <= 0L) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .testTag("mini_player_progress"),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Transparent,
                        gapSize = 0.dp
                    )
                } else {
                    var isSeeking by remember(track.key) { mutableStateOf(false) }
                    var seekFraction by remember(track.key) { mutableFloatStateOf(0f) }
                    val displayedFraction = if (isSeeking) seekFraction else progressFraction

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(displayedFraction, 0f..1f)
                            }
                            .pointerInput(track.key, duration) {
                                detectTapGestures { offset ->
                                    if (duration > 0L) {
                                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        onSeekTo((frac * duration).toLong())
                                    }
                                }
                            }
                            .pointerInput(track.key, duration) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        if (duration > 0L) {
                                            isSeeking = true
                                            seekFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        if (duration > 0L) {
                                            change.consume()
                                            seekFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        }
                                    },
                                    onDragEnd = {
                                        if (isSeeking && duration > 0L) {
                                            onSeekTo((seekFraction * duration).toLong())
                                        }
                                        isSeeking = false
                                    },
                                    onDragCancel = {
                                        isSeeking = false
                                    }
                                )
                            }
                            .testTag("mini_player_progress"),
                        contentAlignment = Alignment.TopStart
                    ) {
                        val barHeight = if (isSeeking) 4.dp else 2.5.dp
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(barHeight)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(displayedFraction)
                                .height(barHeight)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = if (state.isBuffering && duration <= 0L) 10.dp else 0.dp,
                            bottom = 10.dp
                        )
                ) {
                    // Küçük kare albüm kapağı (~48dp, yuvarlatılmış köşeler)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        animatedDominantColor.copy(alpha = 0.45f),
                                        MaterialTheme.colorScheme.secondaryContainer
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        if (!track.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = track.thumbnailUrl,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    // Şarkı adı + kanal adı (yüzen net metin)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                shadow = textShadow
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.sourceType == PlaybackSourceType.PREVIEW) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.preview_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = track.channelName,
                                style = MaterialTheme.typography.bodySmall.copy(shadow = textShadow),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Sağ tarafta yüzen Oynat/Duraklat, Sonraki ve Kapat ikonları
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mini_player_play_pause")
                    ) {
                        if (state.isBuffering && !state.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) {
                                    stringResource(R.string.library_pause_action)
                                } else {
                                    stringResource(R.string.library_play_action)
                                },
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onNext,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mini_player_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .testTag("mini_player_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.mini_player_close),
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bir parçayı mevcut çalma listelerinden birine eklemek veya yeni liste oluşturmak için ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistBottomSheet(
    track: AuraTrackRef,
    playlists: List<AuraPlaylist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (AuraPlaylist) -> Unit,
    onCreateAndAdd: (String) -> Unit
) {
    var showInlineCreate by remember { mutableStateOf(playlists.isEmpty()) }
    var newPlaylistName by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.add_to_playlist),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(14.dp))

            if (showInlineCreate) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text(stringResource(R.string.playlist_name_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("inline_create_playlist_input")
                    )
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            if (newPlaylistName.isNotBlank()) {
                                onCreateAndAdd(newPlaylistName)
                            }
                        },
                        enabled = newPlaylistName.isNotBlank(),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("inline_create_playlist_confirm")
                    ) {
                        Text(stringResource(R.string.playlist_create_confirm))
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showInlineCreate = true }
                        .testTag("sheet_new_playlist_row")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.playlist_create),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (playlists.isNotEmpty()) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(playlist) }
                                .testTag("sheet_playlist_item_${playlist.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.playlist_track_count, playlist.tracks.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Yeni çalma listesi adı girmek için açılan diyalog.
 */
@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.playlist_create),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.playlist_name_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_playlist_name_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("create_playlist_confirm_button")
            ) {
                Text(stringResource(R.string.playlist_create_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Çalma listesi silme işlemini onaylayan uyarı penceresi.
 */
@Composable
fun DeletePlaylistConfirmDialog(
    playlist: AuraPlaylist,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.playlist_delete_confirm_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = stringResource(R.string.playlist_delete_confirm_body, playlist.name),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_delete_playlist_button")
            ) {
                Text(stringResource(R.string.delete_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Kütüphanedeki indirilen bir parçayı kalıcı olarak silmeden önce onay isteyen uyarı penceresi.
 */
@Composable
fun DeleteLibraryTrackConfirmDialog(
    item: DownloadedMediaItem,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val cleanTitle = item.displayName.substringBeforeLast('.').ifBlank { item.displayName }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.library_delete_confirm_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.library_delete_confirm_message),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = cleanTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_delete_library_track_button")
            ) {
                Text(stringResource(R.string.delete_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_delete_library_track_button")
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Aktif indirme ve LAME dönüştürme ilerlemesini gösteren üst bilgi kartı.
 */
@Composable
fun DownloadProgressBanner(
    state: DownloadProgressState,
    onDismiss: () -> Unit,
    onCancelDownload: () -> Unit = {},
    onTryAnotherServer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state !is DownloadProgressState.Idle,
        enter = fadeIn() + slideInVertically(),
        exit = fadeOut() + slideOutVertically(),
        modifier = modifier
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("download_progress_banner"),
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val qualityNoteText = when (state) {
                    is DownloadProgressState.Preparing -> state.qualityNote
                    is DownloadProgressState.Downloading -> state.qualityNote
                    is DownloadProgressState.Converting -> state.qualityNote
                    is DownloadProgressState.Completed -> state.qualityNote
                    else -> null
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val titleText = when (state) {
                        is DownloadProgressState.Preparing -> state.title
                        is DownloadProgressState.Downloading -> state.title
                        is DownloadProgressState.Converting -> state.title
                        is DownloadProgressState.Completed -> state.title
                        is DownloadProgressState.Failed -> state.title
                        DownloadProgressState.Idle -> ""
                    }
                    when (state) {
                        is DownloadProgressState.Completed -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        is DownloadProgressState.Failed -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        else -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!qualityNoteText.isNullOrBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.testTag("download_quality_note")
                        ) {
                            Text(
                                text = qualityNoteText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (state is DownloadProgressState.Completed || state is DownloadProgressState.Failed) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dismiss_download_banner")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.track_info_close)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                when (state) {
                    is DownloadProgressState.Preparing -> {
                        Text(
                            text = state.serverStatusText ?: stringResource(R.string.download_starting),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!state.serverStatusText.isNullOrBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = if (!state.serverStatusText.isNullOrBlank()) {
                                Modifier.testTag("download_piped_status_text")
                            } else {
                                Modifier
                            }
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                gapSize = 0.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            IconButton(
                                onClick = onCancelDownload,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .testTag("cancel_download_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    is DownloadProgressState.Downloading -> {
                        if (!state.serverStatusText.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .padding(bottom = 4.dp)
                                    .testTag("download_piped_status_text")
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.5.dp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = state.serverStatusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        val progressMsg = if (!state.speedText.isNullOrBlank()) {
                            stringResource(R.string.download_progress_with_speed, state.progressPercent, state.speedText)
                        } else {
                            stringResource(R.string.download_progress, state.progressPercent)
                        }
                        Text(
                            text = progressMsg,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LinearProgressIndicator(
                                progress = { state.progressPercent.coerceIn(0, 100) / 100f },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                gapSize = 0.dp,
                                drawStopIndicator = {}
                            )
                            Spacer(Modifier.width(6.dp))
                            IconButton(
                                onClick = onCancelDownload,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .testTag("cancel_download_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    is DownloadProgressState.Converting -> {
                        val baseProgressText = stringResource(
                            R.string.download_converting_progress,
                            state.progressPercent
                        )
                        val convertingText = if (!state.estimatedRemainingText.isNullOrBlank()) {
                            "$baseProgressText · ${state.estimatedRemainingText}"
                        } else {
                            baseProgressText
                        }
                        Text(
                            text = convertingText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("conversion_progress_text")
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LinearProgressIndicator(
                                progress = { state.progressPercent.coerceIn(0, 100) / 100f },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                gapSize = 0.dp,
                                drawStopIndicator = {}
                            )
                            Spacer(Modifier.width(6.dp))
                            IconButton(
                                onClick = onCancelDownload,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .testTag("cancel_download_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (state.showSlowHint) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.download_converting_slow_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("conversion_slow_hint")
                            )
                        }
                    }
                    is DownloadProgressState.Completed -> {
                        Text(
                            text = state.warningMessage ?: stringResource(R.string.download_complete_title),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.warningMessage != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }
                    is DownloadProgressState.Failed -> {
                        Column {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            val isFolderPermissionError = state.errorMessage.contains("klasörü", ignoreCase = true)
                            if (!isFolderPermissionError) {
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = onTryAnotherServer,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("try_another_server_button")
                                ) {
                                    Text(stringResource(R.string.download_try_another_server))
                                }
                            }
                        }
                    }
                    DownloadProgressState.Idle -> Unit
                }
            }
        }
    }
}

/**
 * Aynı anda çalışan indirmeleri üst üste yığmadan tek bir kompakt satırda özetleyen banner.
 * Tıklandığında tüm aktif indirmelerin ayrıntılarını ve iptal düğmelerini gösteren BottomSheet açar.
 */
@Composable
fun CompactMultiDownloadBanner(
    tasks: List<DownloadTaskItem>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = tasks.isNotEmpty(),
        enter = fadeIn() + slideInVertically(),
        exit = fadeOut() + slideOutVertically(),
        modifier = modifier
    ) {
        val activeTasks = tasks.filter {
            it.state is DownloadProgressState.Preparing ||
                it.state is DownloadProgressState.Downloading ||
                it.state is DownloadProgressState.Converting
        }
        val activeCount = activeTasks.size
        val singleActiveTask = activeTasks.singleOrNull()
        val hasOnlyFailures = activeCount == 0 && tasks.any { it.state is DownloadProgressState.Failed }

        val headline = when {
            singleActiveTask != null -> singleActiveTask.track.title
            activeCount == 1 -> stringResource(R.string.downloads_in_progress_single)
            activeCount > 1 -> stringResource(R.string.downloads_in_progress_banner, activeCount)
            hasOnlyFailures -> tasks.firstOrNull { it.state is DownloadProgressState.Failed }?.track?.title
                ?: stringResource(R.string.active_downloads_sheet_title)
            else -> stringResource(R.string.download_complete_title)
        }

        val liveStatusText = when (val s = singleActiveTask?.state) {
            is DownloadProgressState.Preparing -> s.serverStatusText ?: stringResource(R.string.download_starting)
            is DownloadProgressState.Downloading -> {
                if (!s.speedText.isNullOrBlank()) {
                    stringResource(R.string.download_progress_with_speed, s.progressPercent, s.speedText)
                } else {
                    stringResource(R.string.download_progress, s.progressPercent)
                }
            }
            is DownloadProgressState.Converting -> {
                val baseProgressText = stringResource(R.string.download_converting_progress, s.progressPercent)
                if (!s.estimatedRemainingText.isNullOrBlank()) {
                    "$baseProgressText · ${s.estimatedRemainingText}"
                } else {
                    baseProgressText
                }
            }
            else -> stringResource(R.string.downloads_tap_to_view)
        }

        val liveProgressFraction: Float? = when (val s = singleActiveTask?.state) {
            is DownloadProgressState.Downloading -> s.progressPercent.coerceIn(0, 100) / 100f
            is DownloadProgressState.Converting -> s.progressPercent.coerceIn(0, 100) / 100f
            else -> null
        }

        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("compact_multi_download_banner"),
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            border = BorderStroke(
                1.dp,
                if (hasOnlyFailures) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when {
                        activeCount > 0 -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        hasOnlyFailures -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = liveStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = when (singleActiveTask?.state) {
                                is DownloadProgressState.Converting -> MaterialTheme.colorScheme.secondary
                                is DownloadProgressState.Downloading -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = tasks.size.toString(),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (singleActiveTask != null) {
                    Spacer(Modifier.height(8.dp))
                    if (liveProgressFraction != null) {
                        LinearProgressIndicator(
                            progress = { liveProgressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp)),
                            color = if (singleActiveTask.state is DownloadProgressState.Converting) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            gapSize = 0.dp,
                            drawStopIndicator = {}
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp)),
                            gapSize = 0.dp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Devam eden (en fazla 3 eşzamanlı) ve bekleyen indirmeleri listeleyen ModalBottomSheet.
 * Her indirme için ilerleme çubuğu, dönüştürme yüzdesi ve ayrı İptal ("X") düğmesi sunar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveDownloadsBottomSheet(
    tasks: List<DownloadTaskItem>,
    onDismiss: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (DownloadTaskItem) -> Unit,
    onDismissTask: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("active_downloads_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.active_downloads_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(14.dp))

            if (tasks.isEmpty()) {
                Text(
                    text = stringResource(R.string.downloads_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(
                        items = tasks,
                        key = { it.taskId }
                    ) { item ->
                        ActiveDownloadTaskCard(
                            item = item,
                            onCancel = { onCancelTask(item.taskId) },
                            onRetry = { onRetryTask(item) },
                            onDismiss = { onDismissTask(item.taskId) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Aktif İndirmeler alt sayfasındaki tekil indirme satırı kartı.
 */
@Composable
private fun ActiveDownloadTaskCard(
    item: DownloadTaskItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val state = item.state
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_download_row_${item.taskId}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.track.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.mediaLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                when (state) {
                    is DownloadProgressState.Completed,
                    is DownloadProgressState.Failed -> {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dismiss_download_task_${item.taskId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.track_info_close)
                            )
                        }
                    }
                    is DownloadProgressState.Idle -> Unit
                    else -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cancel_download_task_${item.taskId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cancel),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            when (state) {
                is DownloadProgressState.Preparing -> {
                    Text(
                        text = state.serverStatusText ?: stringResource(R.string.download_starting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        gapSize = 0.dp
                    )
                }
                is DownloadProgressState.Downloading -> {
                    val progressMsg = if (!state.speedText.isNullOrBlank()) {
                        stringResource(R.string.download_progress_with_speed, state.progressPercent, state.speedText)
                    } else {
                        stringResource(R.string.download_progress, state.progressPercent)
                    }
                    Text(
                        text = progressMsg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { state.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                }
                is DownloadProgressState.Converting -> {
                    val baseProgressText = stringResource(
                        R.string.download_converting_progress,
                        state.progressPercent
                    )
                    val convertingText = if (!state.estimatedRemainingText.isNullOrBlank()) {
                        "$baseProgressText · ${state.estimatedRemainingText}"
                    } else {
                        baseProgressText
                    }
                    Text(
                        text = convertingText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { state.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                    if (state.showSlowHint) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.download_converting_slow_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                is DownloadProgressState.Completed -> {
                    Text(
                        text = state.warningMessage ?: stringResource(R.string.download_complete_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.warningMessage != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.secondary
                    )
                }
                is DownloadProgressState.Failed -> {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    val isFolderPermissionError = state.errorMessage.contains("klasörü", ignoreCase = true)
                    if (!isFolderPermissionError) {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.download_try_another_server))
                        }
                    }
                }
                DownloadProgressState.Idle -> Unit
            }
        }
    }
}

/**
 * Yalnızca mevcut olan MP4 video çözünürlüklerini listeleyen ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp4ResolutionBottomSheet(
    track: YouTubeTrackResult,
    resolutions: List<VideoResolutionOption>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSelectResolution: (VideoResolutionOption) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.sheet_mp4_title),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.sheet_mp4_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(16.dp))

            when {
                isLoading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sheet_mp4_loading),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                resolutions.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.sheet_mp4_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
                else -> {
                    resolutions.forEach { option ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { onSelectResolution(option) }
                                .testTag("mp4_resolution_${option.resolutionLabel}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Videocam,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = option.resolutionLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = option.fileExtension.uppercase(Locale.US),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kütüphanedeki bir dosyanın yol, boyut, süre ve RMS genliğini gösteren tanılama penceresi.
 */
@Composable
fun TrackInfoDialog(
    item: DownloadedMediaItem,
    isComputingRms: Boolean,
    activeUriScheme: UriSchemeMode,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.track_info_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                HorizontalDivider()
                InfoRow(
                    label = stringResource(R.string.track_info_path),
                    value = item.filePath
                )
                InfoRow(
                    label = stringResource(R.string.track_info_size),
                    value = AuraFormatters.formatFileSize(item.sizeBytes)
                )
                InfoRow(
                    label = stringResource(R.string.track_info_duration),
                    value = AuraFormatters.formatDurationMs(item.durationMs)
                )
                val rmsDisplay = when {
                    item.mediaType != MediaType.AUDIO -> stringResource(R.string.track_info_rms_na)
                    isComputingRms -> stringResource(R.string.track_info_rms_calculating)
                    item.rmsAmplitude != null -> String.format(Locale.US, "%.6f", item.rmsAmplitude)
                    else -> stringResource(R.string.track_info_rms_na)
                }
                InfoRow(
                    label = stringResource(R.string.track_info_rms),
                    value = rmsDisplay
                )
                InfoRow(
                    label = stringResource(R.string.track_info_uri_scheme),
                    value = if (activeUriScheme == UriSchemeMode.CONTENT) "content://" else "file://"
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("track_info_close_button")
            ) {
                Text(stringResource(R.string.track_info_close))
            }
        }
    )
}

/**
 * Bilgi diyalogundaki tekil etiket-değer satırını çizer.
 */
@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Kütüphane ve Favoriler için İsim, Tarih ve Süreye göre sıralama seçimi sunan ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibrarySortBottomSheet(
    selectedOption: LibrarySortOption,
    onDismiss: () -> Unit,
    onSelectOption: (LibrarySortOption) -> Unit
) {
    val options = listOf(
        LibrarySortOption.NAME_ASC to stringResource(R.string.sort_name_asc),
        LibrarySortOption.NAME_DESC to stringResource(R.string.sort_name_desc),
        LibrarySortOption.DATE_NEWEST to stringResource(R.string.sort_date_newest),
        LibrarySortOption.DATE_OLDEST to stringResource(R.string.sort_date_oldest),
        LibrarySortOption.DURATION_SHORT to stringResource(R.string.sort_duration_short),
        LibrarySortOption.DURATION_LONG to stringResource(R.string.sort_duration_long)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("library_sort_sheet")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.library_sort_title),
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Spacer(Modifier.height(14.dp))

            options.forEach { (option, label) ->
                val active = option == selectedOption
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        1.dp,
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { onSelectOption(option) }
                        .testTag("sort_option_${option.name}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 5 bantlı (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz) ve 6 ön ayarlı Ekolayzır alt sayfası.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBottomSheet(
    state: EqualizerUiState,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandLevelChange: (Int, Int) -> Unit
) {
    val presetLabels = listOf(
        EqualizerPreset.NORMAL to stringResource(R.string.eq_preset_normal),
        EqualizerPreset.BASS_BOOST to stringResource(R.string.eq_preset_bass),
        EqualizerPreset.VOCAL to stringResource(R.string.eq_preset_vocal),
        EqualizerPreset.ROCK to stringResource(R.string.eq_preset_rock),
        EqualizerPreset.POP to stringResource(R.string.eq_preset_pop),
        EqualizerPreset.JAZZ to stringResource(R.string.eq_preset_jazz)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("equalizer_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Equalizer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.equalizer_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("equalizer_enable_switch")
                )
            }

            if (!state.isHardwareSupported) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.equalizer_device_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))

            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(presetLabels) { (preset, label) ->
                    FilterChip(
                        selected = state.enabled && state.selectedPresetIndex == preset.index,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("eq_preset_${preset.name}")
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            val minF = state.minLevelMb.toFloat()
            val maxF = state.maxLevelMb.toFloat().coerceAtLeast(minF + 100f)

            state.bandLevelsMb.forEachIndexed { idx, levelMb ->
                val label = state.bandLabelsHz.getOrElse(idx) {
                    EqualizerUiState.DEFAULT_BAND_LABELS[idx]
                }
                val dbValue = levelMb / 100.0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.width(58.dp)
                    )
                    Slider(
                        value = levelMb.toFloat().coerceIn(minF, maxF),
                        onValueChange = { value ->
                            onBandLevelChange(idx, value.toInt())
                        },
                        valueRange = minF..maxF,
                        enabled = state.enabled,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("eq_band_slider_$idx")
                    )
                    Text(
                        text = String.format(Locale.US, "%+.1f dB", dbValue),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.width(62.dp)
                    )
                }
            }
        }
    }
}

/**
 * Uyku zamanlayıcısı seçeneklerini (15 dk, 30 dk, 1 saat, 2 saat, Kapat) sunan ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    sleepTimerState: SleepTimerUiState,
    onDismiss: () -> Unit,
    onSelectDurationMinutes: (Int) -> Unit,
    onTurnOff: () -> Unit
) {
    val options = listOf(
        15 to stringResource(R.string.sleep_timer_15m),
        30 to stringResource(R.string.sleep_timer_30m),
        60 to stringResource(R.string.sleep_timer_1h),
        120 to stringResource(R.string.sleep_timer_2h)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp)
                .testTag("sleep_timer_sheet")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.sleep_timer_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                if (sleepTimerState.isActive && sleepTimerState.remainingSeconds > 0L) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = AuraSleepTimerFormatter.formatCountdown(sleepTimerState.remainingSeconds),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.sleep_timer_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (minutes, label) ->
                    val selected = sleepTimerState.isActive && sleepTimerState.selectedMinutes == minutes
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectDurationMinutes(minutes) }
                            .testTag("sleep_timer_option_$minutes")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Kapat seçeneği
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onTurnOff() }
                        .testTag("sleep_timer_option_off")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TimerOff,
                            contentDescription = null,
                            tint = if (sleepTimerState.isActive) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sleep_timer_off),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (sleepTimerState.isActive) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}
