package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AuraPlaylist
import com.example.data.AuraTrackRef
import com.example.data.DownloadProgressState
import com.example.data.DownloadedMediaItem
import com.example.data.LibrarySortOption
import com.example.data.MediaType
import com.example.data.Mp3Quality
import com.example.data.UriSchemeMode
import com.example.data.VideoResolutionOption
import com.example.data.YouTubeTrackResult
import com.example.player.EqualizerPreset
import com.example.player.EqualizerUiState
import com.example.player.NowPlayingState
import com.example.player.PlaybackSourceType
import com.example.ui.theme.LocalAuraThemeExtras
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
 * Tüm alt ekranların üzerinde yüzen, üstte 2dp ilerleme çizgili, dokunma ve yukarı kaydırma
 * ile tam ekran Şimdi Çalıyor'u açan yeniden tasarlanmış Mini Oynatıcı çubuğu.
 */
@Composable
fun FloatingMiniPlayerBar(
    state: NowPlayingState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = state.activeTrack ?: return
    val duration = state.durationMs.coerceAtLeast(0L)
    val progressFraction = if (duration > 0L) {
        (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    var cumulativeDragY by remember { mutableFloatStateOf(0f) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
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
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onOpenNowPlaying)
            .testTag("floating_mini_player"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Üst kenarda 2dp ince oynatma ilerleme çubuğu
            if (state.isBuffering && duration <= 0L) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .testTag("mini_player_progress"),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            } else {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .testTag("mini_player_progress"),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                // Küçük kare albüm kapağı (~48dp, yuvarlatılmış köşeler)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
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

                // Şarkı adı (kalın, tek satır) + kanal adı (küçük, gri)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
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
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Sağ tarafta büyük (~28dp) primary renkli Oynat/Duraklat ve Sonraki ikonları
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

                // Küçük ve silik (~24dp) ikincil metin renkli kapatma (X) ikonu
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
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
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
 * Aktif indirme ve LAME dönüştürme ilerlemesini gösteren üst bilgi kartı.
 */
@Composable
fun DownloadProgressBanner(
    state: DownloadProgressState,
    onDismiss: () -> Unit,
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
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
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
                            text = stringResource(R.string.download_starting),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
                            progress = { state.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is DownloadProgressState.Converting -> {
                        Text(
                            text = stringResource(R.string.download_converting, state.bitrateKbps),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
                            val isIpBlock = state.errorMessage.contains("403") ||
                                    state.errorMessage.contains("IP") ||
                                    state.errorMessage.contains("engeli") ||
                                    state.errorMessage.contains("VPN")
                            if (isIpBlock) {
                                Spacer(Modifier.height(8.dp))
                                val context = androidx.compose.ui.platform.LocalContext.current
                                Button(
                                    onClick = {
                                        runCatching {
                                            val intent = android.content.Intent(
                                                android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse("https://play.google.com/store/search?q=free%20vpn&c=apps")
                                            )
                                            context.startActivity(intent)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("download_with_vpn_button")
                                ) {
                                    Text(stringResource(R.string.download_with_vpn))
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
 * MP3 indirme için 128 / 192 / 320 kbps kalite seçimi sunan ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3QualityBottomSheet(
    track: YouTubeTrackResult,
    defaultQuality: Mp3Quality,
    onDismiss: () -> Unit,
    onConfirmDownload: (Mp3Quality) -> Unit
) {
    var selectedQuality by remember(track.id, defaultQuality) { mutableStateOf(defaultQuality) }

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
                text = stringResource(R.string.sheet_mp3_title),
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
                text = stringResource(R.string.sheet_mp3_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(16.dp))

            val labels = mapOf(
                Mp3Quality.Q128 to stringResource(R.string.quality_128),
                Mp3Quality.Q192 to stringResource(R.string.quality_192),
                Mp3Quality.Q320 to stringResource(R.string.quality_320)
            )

            Mp3Quality.entries.forEach { quality ->
                val isSelected = quality == selectedQuality
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { selectedQuality = quality }
                        .testTag("mp3_quality_option_${quality.kbps}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { selectedQuality = quality }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = labels[quality].orEmpty(),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { onConfirmDownload(selectedQuality) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("confirm_mp3_download_button")
            ) {
                Text(text = stringResource(R.string.download_audio_action))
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

