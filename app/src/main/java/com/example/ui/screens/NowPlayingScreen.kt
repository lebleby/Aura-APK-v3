package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AuraTrackRef
import com.example.player.AuraSleepTimerFormatter
import com.example.player.NowPlayingState
import com.example.player.PlaybackSourceType
import com.example.player.SleepTimerUiState
import com.example.ui.components.AuraFormatters
import com.example.ui.components.FavoriteHeartButton

/**
 * Büyük albüm kapağı, sarma çubuğu, karıştırma/tekrar ve tam oynatma denetimlerini sunan Tam Ekran Şimdi Çalıyor / Çalar ekranı.
 */
@Composable
fun NowPlayingScreen(
    state: NowPlayingState,
    favoriteKeys: Set<String>,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (AuraTrackRef) -> Unit,
    onAddToPlaylist: (AuraTrackRef) -> Unit,
    onOpenEqualizer: () -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
    onGoToLibrary: () -> Unit = {},
    sleepTimerState: SleepTimerUiState = SleepTimerUiState(),
    onOpenSleepTimer: () -> Unit = {}
) {
    BackHandler(enabled = true, onBack = onBack)

    val track = state.activeTrack
    val canMinimize = showBackButton || track != null
    var cumulativeDragY by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .pointerInput(track?.key) {
                detectVerticalDragGestures(
                    onDragStart = { cumulativeDragY = 0f },
                    onVerticalDrag = { _, dragAmount -> cumulativeDragY += dragAmount },
                    onDragEnd = {
                        if (cumulativeDragY > 72f) {
                            onBack()
                        }
                        cumulativeDragY = 0f
                    },
                    onDragCancel = { cumulativeDragY = 0f }
                )
            }
            .testTag("now_playing_screen")
    ) {
        val isWide = maxWidth >= 600.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Üst araç çubuğu: küçült/geri, başlık, ekolayzır, favori ve çalma listesine ekle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (canMinimize) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.player_minimize),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Column(
                    horizontalAlignment = if (canMinimize) Alignment.CenterHorizontally else Alignment.Start,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = if (canMinimize) 0.dp else 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.now_playing_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.sourceType == PlaybackSourceType.PREVIEW) {
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.preview_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (track != null && !state.isTestTone) {
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_equalizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = stringResource(R.string.equalizer_title)
                        )
                    }
                    FavoriteHeartButton(
                        isFavorite = track.key in favoriteKeys,
                        onClick = { onToggleFavorite(track) },
                        testTagValue = "now_playing_favorite_button"
                    )
                    IconButton(
                        onClick = { onAddToPlaylist(track) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_add_playlist_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = stringResource(R.string.add_to_playlist)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_equalizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = stringResource(R.string.equalizer_title)
                        )
                    }
                }

                // Sağ üst köşe Uyku Zamanlayıcısı (Ay ikonu + aktifken parlama ve altında geri sayım)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (sleepTimerState.isActive) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        } else {
                            MaterialTheme.colorScheme.background.copy(alpha = 0f)
                        },
                        border = if (sleepTimerState.isActive) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                        } else {
                            null
                        },
                        shadowElevation = if (sleepTimerState.isActive) 6.dp else 0.dp
                    ) {
                        IconButton(
                            onClick = onOpenSleepTimer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("now_playing_sleep_timer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = stringResource(R.string.sleep_timer_title),
                                tint = if (sleepTimerState.isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                    if (sleepTimerState.isActive && sleepTimerState.remainingSeconds > 0L) {
                        Text(
                            text = AuraSleepTimerFormatter.formatCountdown(sleepTimerState.remainingSeconds),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .testTag("now_playing_sleep_timer_countdown")
                        )
                    }
                }
            }

            if (track == null) {
                PlayerEmptyState(
                    onGoToLibrary = onGoToLibrary,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else if (isWide) {
                // Tablet / yatay ekranlar için yan yana düzen
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    AlbumArtBox(
                        track = track,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 320.dp)
                            .aspectRatio(1f)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        NowPlayingTrackMetadata(track = track, centered = false)
                        Spacer(Modifier.height(20.dp))
                        NowPlayingSeekAndControls(
                            state = state,
                            onSeekTo = onSeekTo,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat
                        )
                    }
                }
            } else {
                // Dikey telefonlar için klasik tam ekran düzeni
                Spacer(Modifier.weight(0.5f))
                AlbumArtBox(
                    track = track,
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .widthIn(max = 340.dp)
                        .aspectRatio(1f)
                )
                Spacer(Modifier.height(28.dp))
                NowPlayingTrackMetadata(track = track, centered = true)
                Spacer(Modifier.height(24.dp))
                NowPlayingSeekAndControls(
                    state = state,
                    onSeekTo = onSeekTo,
                    onTogglePlayPause = onTogglePlayPause,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat
                )
                Spacer(Modifier.weight(0.7f))
            }
        }
    }
}

/**
 * Çalan parça olmadığında bilgilendirici boş durum ve "Kitaplığa Git" yönlendirme düğmesini gösterir.
 */
@Composable
private fun PlayerEmptyState(
    onGoToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .padding(horizontal = 24.dp)
            .testTag("player_empty_state")
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.size(96.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.player_empty_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("player_empty_title")
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.player_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onGoToLibrary,
            modifier = Modifier
                .height(48.dp)
                .testTag("player_go_to_library_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = stringResource(R.string.player_go_to_library))
        }
    }
}

/**
 * Büyük yuvarlatılmış albüm kapağı kutusu; yerel veya kapaksız parçalarda stüdyo gradyanı gösterir.
 */
@Composable
private fun AlbumArtBox(
    track: AuraTrackRef,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 8.dp,
        shadowElevation = 14.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                modifier = Modifier.size(96.dp)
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
    }
}

/**
 * Şarkı adı ve kanal/sanatçı bilgilerini görüntüler.
 */
@Composable
private fun NowPlayingTrackMetadata(
    track: AuraTrackRef,
    centered: Boolean
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = track.title,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = track.channelName,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Sarma çubuğu, zaman göstergeleri ve karıştırma/önceki/oynat/sonraki/tekrar düğmelerini çizer.
 */
@Composable
private fun NowPlayingSeekAndControls(
    state: NowPlayingState,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    val totalDuration = state.durationMs.coerceAtLeast(1L)
    var isUserSeeking by remember { mutableStateOf(false) }
    var sliderDragPos by remember { mutableFloatStateOf(0f) }

    val liveFraction = (state.positionMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
    val displayedFraction = if (isUserSeeking) sliderDragPos else liveFraction
    val displayedPositionMs = if (isUserSeeking) {
        (sliderDragPos * totalDuration).toLong()
    } else {
        state.positionMs
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        val barHeight = if (isUserSeeking) 7.dp else 5.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(displayedFraction, 0f..1f)
                }
                .pointerInput(totalDuration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeekTo((frac * totalDuration).toLong())
                    }
                }
                .pointerInput(totalDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isUserSeeking = true
                            sliderDragPos = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            sliderDragPos = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            isUserSeeking = false
                            onSeekTo((sliderDragPos * totalDuration).toLong())
                        },
                        onDragCancel = {
                            isUserSeeking = false
                        }
                    )
                }
                .testTag("now_playing_seek_slider"),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayedFraction)
                        .height(barHeight)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = AuraFormatters.formatDurationMs(displayedPositionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = AuraFormatters.formatDurationMs(state.durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(18.dp))

        // Ana oynatma düğmeleri satırı
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Karıştır (Shuffle) düğmesi
            Surface(
                shape = CircleShape,
                color = if (state.shuffleEnabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.background.copy(alpha = 0f)
                }
            ) {
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_shuffle_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.player_shuffle),
                        tint = if (state.shuffleEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Önceki şarkı düğmesi
            IconButton(
                onClick = onPrevious,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("now_playing_previous_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous),
                    modifier = Modifier.size(36.dp)
                )
            }

            // Büyük Oynat / Duraklat düğmesi
            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(72.dp)
                    .testTag("now_playing_play_pause_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.isBuffering && !state.isPlaying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) {
                                stringResource(R.string.library_pause_action)
                            } else {
                                stringResource(R.string.library_play_action)
                            },
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            // Sonraki şarkı düğmesi
            IconButton(
                onClick = onNext,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("now_playing_next_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.player_next),
                    modifier = Modifier.size(36.dp)
                )
            }

            // Tekrar (Repeat: OFF -> ALL -> ONE) düğmesi
            val repeatActive = state.repeatMode != Player.REPEAT_MODE_OFF
            val repeatDesc = when (state.repeatMode) {
                Player.REPEAT_MODE_ALL -> stringResource(R.string.player_repeat_all)
                Player.REPEAT_MODE_ONE -> stringResource(R.string.player_repeat_one)
                else -> stringResource(R.string.player_repeat_off)
            }
            Surface(
                shape = CircleShape,
                color = if (repeatActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.background.copy(alpha = 0f)
                }
            ) {
                IconButton(
                    onClick = onCycleRepeat,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_repeat_button")
                ) {
                    Icon(
                        imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                        contentDescription = repeatDesc,
                        tint = if (repeatActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}
